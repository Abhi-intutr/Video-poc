package com.example.poshvideo.service;

import com.example.poshvideo.gemini.GeminiException;
import com.example.poshvideo.model.Fact;
import com.example.poshvideo.model.Job;
import com.example.poshvideo.model.JobStatus;
import com.example.poshvideo.model.RunStep;
import com.example.poshvideo.model.RunStep.Key;
import com.example.poshvideo.model.RunStep.State;
import com.example.poshvideo.store.JobStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;

/** Runs one step for the step-by-step buttons and records its time, usage and cost in the job's audit. */
@Service
public class ManualStepService {

    private final JobService jobs;
    private final ProductionService production;
    private final JobStore store;
    private final UsageMeter meter;

    public ManualStepService(JobService jobs, ProductionService production, JobStore store, UsageMeter meter) {
        this.jobs = jobs;
        this.production = production;
        this.store = store;
        this.meter = meter;
    }

    public Job buildFacts(String id, String sourceDocuments) {
        return perform(id, Key.FACTS, () -> jobs.buildFacts(id, sourceDocuments),
                job -> job.factSheet.size() + " draft facts, waiting for review");
    }

    public Job sampleFacts(String id) {
        return perform(id, Key.FACTS, () -> jobs.loadSampleFacts(id),
                job -> job.factSheet.size() + " sample facts, waiting for review");
    }

    public Job saveFacts(String id, List<Fact> facts) {
        return review(id, Key.FACTS, () -> jobs.saveFacts(id, facts),
                job -> job.factSheet.stream().filter(Fact::isApproved).count() + " of " + job.factSheet.size()
                        + " facts approved by a person");
    }

    public Job writeScript(String id, boolean useCheckFeedback) {
        return perform(id, Key.SCRIPT, () -> jobs.writeScript(id, useCheckFeedback), VideoRunService::scriptResult);
    }

    public Job checkScript(String id) {
        return perform(id, Key.CHECK, () -> jobs.checkScript(id), job -> {
            if (!job.checkReport.passed()) {
                throw VideoRunService.rejected("The script failed the check.", job);
            }
            return "Passed, waiting for approval";
        });
    }

    public Job approveScript(String id) {
        return review(id, Key.CHECK, () -> jobs.approveScript(id), job -> "Passed, approved by a person");
    }

    /** Starts production again from the approved script, which removes the pictures, voice and video. */
    public Job prepare(String id) {
        return review(id, Key.CHECK, () -> jobs.prepareProduction(id), job -> "Passed, approved by a person");
    }

    public Job images(String id) {
        return perform(id, Key.ILLUSTRATIONS, () -> jobs.generateImages(id),
                job -> job.production.scenes.size() + " illustrations");
    }

    public Job voice(String id, String language) {
        boolean hindi = "hindi".equals(language.trim().toLowerCase(Locale.ROOT));
        return perform(id, hindi ? Key.HINDI : Key.VOICE, () -> jobs.generateVoice(id, language),
                job -> hindi ? "Hindi voice" : "Full English narration");
    }

    /** Missing pictures or voice are made first, each as its own step, so the audit shows what was paid for. */
    public Job illustratedVideo(String id) {
        Job job = jobs.get(id);
        synchronized (job) {
            missingImages(job);
            if (canProduce(job) && !production.hasTimedEnglishVoice(job)) {
                voice(id, "english");
            }
            return perform(id, Key.VIDEO, () -> jobs.generateIllustratedVideo(id),
                    j -> "MP4 made on this server, no paid service used");
        }
    }

    public Job hindi(String id) {
        return perform(id, Key.HINDI, () -> jobs.generateHindi(id), job -> "Hindi translation");
    }

    public Job omniVoice(String id) {
        return perform(id, Key.AI_CLIP, () -> jobs.generateOmniVoice(id), job -> "Voice for the 15-second clip");
    }

    public Job omniVideo(String id) {
        Job job = jobs.get(id);
        synchronized (job) {
            missingImages(job);
            return perform(id, Key.AI_CLIP, () -> jobs.generateOmniVideo(id), j -> "15-second AI video");
        }
    }

    private void missingImages(Job job) {
        if (canProduce(job) && !production.hasIllustrations(job)) {
            images(job.id);
        }
    }

    /** Without an approved script the step itself explains what is missing. */
    private static boolean canProduce(Job job) {
        return job.production != null;
    }

    private Job perform(String id, Key key, Supplier<Job> action, Function<Job, String> result) {
        return record(id, key, action, result, false);
    }

    /** A person's decision about a finished step: it changes what happened, not how long the work took. */
    private Job review(String id, Key key, Supplier<Job> action, Function<Job, String> result) {
        return record(id, key, action, result, true);
    }

    private Job record(String id, Key key, Supplier<Job> action, Function<Job, String> result, boolean review) {
        Job job = jobs.get(id);
        synchronized (job) { // Held throughout, so a background run can't start in the middle of a step.
            if (VideoRunService.isActive(job)) {
                throw new BusinessRuleException("This video is being made in the background. Wait until it has finished.");
            }
            RunStep old = find(job, key);
            RunStep begun = old.running();
            meter.take();
            try {
                action.get();
            } catch (RuntimeException e) {
                UsageMeter.Usage used = meter.take();
                if (!isRefusal(e) || !used.isNone()) {
                    save(job, begun.plusUsage(used).failed(VideoRunService.messageFor(e)));
                }
                throw e;
            }
            begun = begun.plusUsage(meter.take());
            RunStep after;
            try {
                String detail = result.apply(job);
                after = review && old.status() == State.DONE ? old.withDetail(detail) : begun.done(detail);
            } catch (BusinessRuleException e) { // The step ran, but its result can't be used. The page shows why.
                after = begun.failed(e.getMessage());
            }
            save(job, after);
            return job;
        }
    }

    /** The click was turned down before any work was done, e.g. no approved facts or a missing key. */
    private static boolean isRefusal(RuntimeException e) {
        return e instanceof BusinessRuleException
                || e instanceof GeminiException g && g.isNotConfigured()
                || e instanceof ElevenLabsException v && v.isNotConfigured();
    }

    /** Saves the step and corrects the others: a new script, for example, makes the old check and video invalid. */
    private void save(Job job, RunStep changed) {
        List<RunStep> steps = new ArrayList<>();
        for (Key key : Key.values()) {
            RunStep old = find(job, key);
            if (key == changed.key()) {
                steps.add(changed);
            } else if (key.optional()) {
                job.runSteps.stream().filter(s -> s.key() == key).forEach(steps::add);
            } else if (old.status() == State.FAILED && key.compareTo(changed.key()) < 0) {
                steps.add(old);
            } else if (!isMade(job, key)) {
                steps.add(old.notStarted());
            } else {
                steps.add(old.status() == State.DONE || old.status() == State.FAILED ? old
                        : old.done("Already made step by step"));
            }
        }
        job.runSteps = List.copyOf(steps);
        store.save(job);
    }

    private boolean isMade(Job job, Key key) {
        return switch (key) {
            case FACTS -> !job.factSheet.isEmpty();
            case SCRIPT -> job.script != null;
            case CHECK -> job.checkReport != null && job.checkReport.prompt2() != null;
            case ILLUSTRATIONS -> production.hasIllustrations(job);
            case VOICE -> production.hasTimedEnglishVoice(job);
            case VIDEO -> job.production != null && job.production.illustratedVideoBase64 != null;
            case HINDI, AI_CLIP -> true;
        };
    }

    private static RunStep find(Job job, Key key) {
        return job.runSteps.stream().filter(s -> s.key() == key).findFirst()
                .orElseGet(() -> RunStep.waiting(key).notStarted());
    }
}
