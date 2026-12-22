package com.example.poshvideo.service;

import com.example.poshvideo.config.PipelineProperties;
import com.example.poshvideo.gemini.GeminiException;
import com.example.poshvideo.model.Fact;
import com.example.poshvideo.model.Job;
import com.example.poshvideo.model.JobStatus;
import com.example.poshvideo.model.RunStep;
import com.example.poshvideo.model.RunStep.Key;
import com.example.poshvideo.model.RunStep.State;
import com.example.poshvideo.store.JobStore;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.UnaryOperator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * The one-button flow: one learning object in, one video out. Runs every step in the background, one video at a
 * time, and saves the state of each step so the page can show it and a failed run can continue where it stopped.
 */
@Service
public class VideoRunService {

    private static final Logger log = LoggerFactory.getLogger(VideoRunService.class);

    private final JobService jobs;
    private final JobStore store;
    private final PipelineProperties props;
    private final UsageMeter meter;
    private final Executor executor;

    @Autowired
    public VideoRunService(JobService jobs, JobStore store, PipelineProperties props, UsageMeter meter) {
        this(jobs, store, props, meter, Executors.newSingleThreadExecutor(Thread.ofPlatform().name("video-run").factory()));
    }

    VideoRunService(JobService jobs, JobStore store, PipelineProperties props, UsageMeter meter, Executor executor) {
        this.jobs = jobs;
        this.store = store;
        this.props = props;
        this.meter = meter;
        this.executor = executor;
    }

    /** A restart kills the background thread, so anything unfinished needs a person to press Retry. */
    @PostConstruct
    void markInterruptedRuns() {
        for (Job job : store.all()) {
            RunStep unfinished = firstUnfinished(job);
            if (unfinished != null && unfinished.status() != State.FAILED) {
                update(job, unfinished.key(), s -> s.failed("The server restarted during this run. Press Retry to continue."));
            }
        }
    }

    @PreDestroy
    void stop() {
        if (executor instanceof ExecutorService service) {
            service.shutdownNow();
        }
    }

    public Job start(String topicDescription, String learningObjective, String role, List<Fact> facts) {
        Set<String> ids = new HashSet<>();
        for (Fact fact : facts) {
            if (fact.id() != null && !fact.id().isBlank() && !ids.add(fact.id())) {
                throw new BusinessRuleException("Two facts share the id " + fact.id() + ".");
            }
        }
        // Pressing the button is the approval; only facts already marked rejected stay out.
        List<Fact> approved = facts.stream()
                .map(f -> "rejected".equals(f.status()) ? f : f.withStatus("approved")).toList();
        long count = approved.stream().filter(Fact::isApproved).count();
        if (count == 0) {
            throw new BusinessRuleException("The fact sheet has no usable facts. Every fact in it is marked rejected.");
        }
        Job job = jobs.create(topicDescription, learningObjective, role);
        jobs.saveFacts(job.id, approved);
        job.runSteps = Arrays.stream(Key.values()).map(RunStep::waiting).toList();
        update(job, Key.FACTS, s -> s.running().done(count + " facts approved"
                + (count < facts.size() ? ", " + (facts.size() - count) + " rejected facts left out" : "")));
        executor.execute(() -> run(job));
        return job;
    }

    public synchronized Job retry(String id) {
        Job job = jobs.get(id);
        RunStep failed = firstUnfinished(job);
        if (failed == null || failed.status() != State.FAILED) {
            throw new BusinessRuleException("Only a failed video can be retried.");
        }
        // Checking the same rejected script again could only pass by luck, so it is rewritten from the feedback.
        if (failed.key() == Key.CHECK && job.checkReport != null && job.checkReport.prompt2() != null
                && !job.checkReport.passed()) {
            update(job, Key.SCRIPT, RunStep::reset);
        }
        job.log("Retry requested");
        update(job, failed.key(), RunStep::reset);
        executor.execute(() -> run(job));
        return job;
    }

    private void run(Job job) {
        meter.take();
        RunStep step;
        while ((step = firstUnfinished(job)) != null) {
            Key key = step.key();
            update(job, key, RunStep::running);
            try {
                String detail = perform(job, key);
                addUsage(job, key);
                update(job, key, s -> s.done(detail));
            } catch (Exception e) {
                addUsage(job, key);
                boolean known = e instanceof GeminiException || e instanceof ElevenLabsException
                        || e instanceof BusinessRuleException;
                if (!known) {
                    log.error("Video run {} failed at {}", job.id, key, e);
                }
                String message = known ? e.getMessage() : "Something went wrong on the server. Its log has the details.";
                job.log(key + " failed: " + message);
                update(job, key, s -> s.failed(message));
                return;
            }
        }
    }

    private String perform(Job job, Key key) {
        return switch (key) {
            case FACTS -> "Facts approved";
            case SCRIPT -> {
                write(job);
                yield "Written in " + job.scriptAttempts + (job.scriptAttempts == 1 ? " attempt" : " attempts");
            }
            case CHECK -> check(job);
            case ILLUSTRATIONS -> {
                jobs.generateImages(job.id);
                yield job.production.scenes.size() + " illustrations";
            }
            case VOICE -> {
                jobs.generateOmniVoice(job.id);
                yield job.production.omniNarration;
            }
            case VIDEO -> {
                jobs.generateOmniVideo(job.id);
                yield "15-second MP4";
            }
        };
    }

    private void write(Job job) {
        jobs.writeScript(job.id, true);
        if (job.status == JobStatus.NEEDS_FACTS) {
            List<String> missing = job.script.missingFacts();
            throw new BusinessRuleException("The fact sheet doesn't cover the learning objective. "
                    + (missing == null || missing.isEmpty() ? "Add more facts" : "Missing: " + String.join("; ", missing))
                    + ". Start a new video with a fuller fact sheet.");
        }
        if (!job.checkReport.codePassed()) {
            throw rejected("The script still broke the rules after " + job.scriptAttempts + " attempts.", job);
        }
    }

    private String check(Job job) {
        int rewrites = 0;
        while (true) {
            jobs.checkScript(job.id);
            if (job.checkReport.passed()) {
                jobs.approveScript(job.id, "automatically after passing every check");
                return rewrites == 0 ? "Passed" : "Passed after " + rewrites + (rewrites == 1 ? " rewrite" : " rewrites");
            }
            if (rewrites == props.maxScriptRetries()) {
                throw rejected("The script failed the check after " + rewrites
                        + " rewrites. Nothing was spent on images, voice or video.", job);
            }
            rewrites++;
            String progress = "Rewriting the script from the check's feedback (" + rewrites + " of "
                    + props.maxScriptRetries() + ")";
            update(job, Key.CHECK, s -> s.withDetail(progress));
            write(job);
        }
    }

    private static BusinessRuleException rejected(String summary, Job job) {
        return new BusinessRuleException(summary + " " + String.join(" ", CheckService.feedbackFrom(job.checkReport)));
    }

    private void addUsage(Job job, Key key) {
        UsageMeter.Usage used = meter.take();
        update(job, key, s -> s.plusUsage(used.inputTokens(), used.outputTokens(), used.characters(), used.costUsd()));
    }

    private static RunStep firstUnfinished(Job job) {
        return job.runSteps.stream().filter(s -> s.status() != State.DONE).findFirst().orElse(null);
    }

    /** Replaces the list instead of editing it, because the page reads it from another thread. */
    private void update(Job job, Key key, UnaryOperator<RunStep> change) {
        List<RunStep> next = new ArrayList<>(job.runSteps);
        next.replaceAll(s -> s.key() == key ? change.apply(s) : s);
        job.runSteps = List.copyOf(next);
        store.save(job);
    }
}
