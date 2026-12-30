package com.example.poshvideo.service;

import com.example.poshvideo.config.ElevenLabsProperties;
import com.example.poshvideo.config.GeminiProperties;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.UnaryOperator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * The one-button flow: one topic in, one video out. Runs every step in the background, one video at a time, and
 * saves the state of each step so the page can show it and a failed run can continue where it stopped.
 */
@Service
public class VideoRunService {

    private static final Logger log = LoggerFactory.getLogger(VideoRunService.class);

    private final JobService jobs;
    private final ProductionService production;
    private final JobStore store;
    private final PipelineProperties props;
    private final GeminiProperties gemini;
    private final ElevenLabsProperties elevenLabs;
    private final VoiceMuxer ffmpeg;
    private final UsageMeter meter;
    private final ExecutorService executor =
            Executors.newSingleThreadExecutor(Thread.ofPlatform().name("video-run").factory());

    public VideoRunService(JobService jobs, ProductionService production, JobStore store, PipelineProperties props,
                           GeminiProperties gemini, ElevenLabsProperties elevenLabs, VoiceMuxer ffmpeg, UsageMeter meter) {
        this.jobs = jobs;
        this.production = production;
        this.store = store;
        this.props = props;
        this.gemini = gemini;
        this.elevenLabs = elevenLabs;
        this.ffmpeg = ffmpeg;
        this.meter = meter;
    }

    /** A restart kills the background thread, so anything unfinished needs a person to press Retry. */
    @PostConstruct
    void markInterruptedRuns() {
        for (Job job : store.all()) {
            if (isActive(job)) {
                update(job, firstUnfinished(job).key(), s -> s.failed("The server restarted during this run. Press Retry to continue."));
            }
        }
    }

    @PreDestroy
    void stop() {
        executor.shutdownNow();
    }

    /** Makes a video from a topic and an uploaded fact sheet. Pressing the button approves its facts. */
    public Job start(String topicDescription, String learningObjective, String role, List<Fact> facts) {
        Set<String> ids = new HashSet<>();
        for (Fact fact : facts) {
            if (fact.id() != null && !fact.id().isBlank() && !ids.add(fact.id())) {
                throw new BusinessRuleException("Two facts share the id " + fact.id() + ".");
            }
        }
        List<Fact> approved = facts.stream()
                .map(f -> "rejected".equals(f.status()) ? f : f.withStatus("approved")).toList();
        long count = approved.stream().filter(Fact::isApproved).count();
        if (count == 0) {
            throw new BusinessRuleException("The fact sheet has no usable facts. Every fact in it is marked rejected.");
        }
        checkSetup(); // Before the job exists, so a missing key leaves nothing behind.
        long rejected = facts.size() - count;
        Job job = jobs.create(topicDescription, learningObjective, role);
        jobs.saveFacts(job.id, approved);
        job.runSteps = List.of(RunStep.waiting(Key.FACTS).running()
                .done(count + (count == 1 ? " fact" : " facts") + " approved from the uploaded fact sheet"
                        + (rejected == 0 ? "" : ", " + rejected + " rejected " + (rejected == 1 ? "fact" : "facts") + " left out")));
        return start(job.id);
    }

    /** Starts, retries or remakes the video. Finished steps are kept, and their cost stays in the audit. */
    public synchronized Job start(String id) {
        Job job = jobs.get(id);
        synchronized (job) { // Waits for a step run by hand to finish.
            if (isActive(job)) {
                throw new BusinessRuleException("This video is already being made.");
            }
            checkSetup();
            job.runSteps = plan(job);
            job.log("Video requested");
            store.save(job);
        }
        executor.execute(() -> run(job));
        return job;
    }

    /** Finds missing keys or a missing ffmpeg before any money is spent. */
    private void checkSetup() {
        if (!gemini.hasApiKey()) {
            throw new BusinessRuleException("GEMINI_API_KEY is not set. Put it in backend/.env and restart.");
        }
        if (!elevenLabs.hasApiKey() || !elevenLabs.hasVoiceId()) {
            throw new BusinessRuleException(
                    "ELEVENLABS_API_KEY or ELEVENLABS_VOICE_ID is not set. Put it in backend/.env and restart.");
        }
        ffmpeg.verifyAvailable();
    }

    private List<RunStep> plan(Job job) {
        List<RunStep> steps = new ArrayList<>();
        boolean newScript = false;
        for (Key key : Key.values()) {
            if (key.optional()) {
                job.runSteps.stream().filter(s -> s.key() == key).forEach(steps::add);
                continue;
            }
            RunStep old = job.runSteps.stream().filter(s -> s.key() == key).findFirst().orElse(RunStep.waiting(key));
            boolean finished = !newScript && isFinished(job, key);
            if (!finished && key.compareTo(Key.CHECK) <= 0) {
                newScript = true; // Approving a script starts production again, so nothing after it can be kept.
            }
            steps.add(!finished ? old.reset()
                    : old.status() == State.DONE ? old : old.reset().done("Already made step by step"));
        }
        return List.copyOf(steps);
    }

    private boolean isFinished(Job job, Key key) {
        return switch (key) {
            case FACTS -> job.factSheet.stream().anyMatch(Fact::isApproved);
            // A script the check rejected is written again; one that was never checked only needs the check.
            case SCRIPT -> job.script != null && job.script.isOk() && job.checkReport != null
                    && (job.checkReport.passed() || (job.checkReport.codePassed() && job.checkReport.prompt2() == null));
            case CHECK -> job.checkReport != null && job.checkReport.passed() && job.production != null;
            case ILLUSTRATIONS -> production.hasIllustrations(job);
            case VOICE -> production.hasTimedEnglishVoice(job);
            case HINDI, AI_CLIP -> true;
            case VIDEO -> false; // Free to make, and pressing the button asks for a new one.
        };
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
            } catch (Throwable e) { // Whatever happens, the audit must not say "running" for ever.
                addUsage(job, key);
                if (!isKnown(e)) {
                    log.error("Video run {} failed at {}", job.id, key, e);
                }
                String message = messageFor(e);
                job.log(key + " failed: " + message);
                update(job, key, s -> s.failed(message));
                return;
            }
        }
    }

    private String perform(Job job, Key key) {
        return switch (key) {
            case FACTS -> facts(job);
            case SCRIPT -> {
                write(job);
                yield scriptResult(job);
            }
            case CHECK -> check(job);
            case ILLUSTRATIONS -> {
                jobs.generateImages(job.id);
                yield job.production.scenes.size() + " illustrations";
            }
            case VOICE -> {
                jobs.generateVoice(job.id, "english");
                yield "Full English narration";
            }
            case VIDEO -> {
                jobs.generateIllustratedVideo(job.id);
                yield "MP4 made on this server, no paid service used";
            }
            case HINDI, AI_CLIP -> throw new IllegalStateException(key + " is only made by hand");
        };
    }

    /** Pressing the button is the approval; facts a person rejected stay out. */
    private String facts(Job job) {
        if (job.factSheet.isEmpty()) {
            jobs.buildFacts(job.id, null);
        }
        jobs.saveFacts(job.id, job.factSheet.stream()
                .map(f -> "draft".equals(f.status()) ? f.withStatus("approved") : f).toList());
        long count = job.factSheet.stream().filter(Fact::isApproved).count();
        if (count == 0) {
            throw new BusinessRuleException("The fact sheet has no usable facts. Every fact in it is marked rejected.");
        }
        return count + " facts approved automatically, not reviewed by a person";
    }

    private void write(Job job) {
        jobs.writeScript(job.id, true);
        scriptResult(job);
    }

    /** @return what the audit says about a usable script; one that can't be used is an error */
    static String scriptResult(Job job) {
        if (job.status == JobStatus.NEEDS_FACTS) {
            List<String> missing = job.script.missingFacts();
            throw new BusinessRuleException("The fact sheet doesn't cover the learning objective. "
                    + (missing == null || missing.isEmpty() ? "Add more facts" : "Missing: " + String.join("; ", missing))
                    + ". Add them in the Fact sheet tab and try again.");
        }
        if (!job.checkReport.codePassed()) {
            throw rejected("The script still broke the rules after " + job.scriptAttempts + " attempts.", job);
        }
        List<String> leftOut = job.script.missingFacts();
        return "Written in " + job.scriptAttempts + (job.scriptAttempts == 1 ? " attempt" : " attempts")
                + (leftOut == null || leftOut.isEmpty() ? ""
                        : ". Left out because the fact sheet doesn't cover it: " + String.join("; ", leftOut));
    }

    private String check(Job job) {
        int rewrites = 0;
        while (true) {
            if (!job.checkReport.passed()) {
                jobs.checkScript(job.id);
            }
            if (job.checkReport.passed()) {
                jobs.approveScript(job.id, "automatically after passing every check");
                return rewrites == 0 ? "Passed" : "Passed after " + rewrites + (rewrites == 1 ? " rewrite" : " rewrites");
            }
            if (rewrites == props.maxScriptRetries()) {
                throw rejected("The script failed the check after " + rewrites
                        + " rewrites. Nothing was spent on pictures or voice.", job);
            }
            rewrites++;
            String progress = "Rewriting the script from the check's feedback (" + rewrites + " of "
                    + props.maxScriptRetries() + ")";
            update(job, Key.CHECK, s -> s.withDetail(progress));
            write(job);
        }
    }

    static BusinessRuleException rejected(String summary, Job job) {
        return new BusinessRuleException(summary + " " + String.join(" ", CheckService.feedbackFrom(job.checkReport)));
    }

    private void addUsage(Job job, Key key) {
        UsageMeter.Usage used = meter.take();
        update(job, key, s -> s.plusUsage(used));
    }

    private static boolean isKnown(Throwable e) {
        return e instanceof GeminiException || e instanceof ElevenLabsException || e instanceof BusinessRuleException;
    }

    /** Only messages written for people reach the audit. */
    static String messageFor(Throwable e) {
        return isKnown(e) ? e.getMessage() : "Something went wrong on the server. Its log has the details.";
    }

    /** True while a background run is queued or working. */
    static boolean isActive(Job job) {
        RunStep next = firstUnfinished(job);
        return next != null && (next.status() == State.WAITING || next.status() == State.RUNNING);
    }

    private static RunStep firstUnfinished(Job job) {
        return job.runSteps.stream().filter(s -> !s.key().optional() && s.status() != State.DONE).findFirst().orElse(null);
    }

    /** Replaces the list instead of editing it, because the page reads it from another thread. */
    private void update(Job job, Key key, UnaryOperator<RunStep> change) {
        List<RunStep> next = new ArrayList<>(job.runSteps);
        next.replaceAll(s -> s.key() == key ? change.apply(s) : s);
        job.runSteps = List.copyOf(next);
        store.save(job);
    }
}
