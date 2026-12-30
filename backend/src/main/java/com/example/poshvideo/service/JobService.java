package com.example.poshvideo.service;

import com.example.poshvideo.gemini.GeminiException;
import com.example.poshvideo.model.Fact;
import com.example.poshvideo.model.Job;
import com.example.poshvideo.model.JobStatus;
import com.example.poshvideo.store.JobStore;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

/** Owns job state transitions. Each step reads what earlier steps stored, so any step can be rerun alone. */
@Service
public class JobService {

    private static final Logger log = LoggerFactory.getLogger(JobService.class);
    private final JobStore store;
    private final FactSheetService factSheets;
    private final ScriptService scripts;
    private final CheckService checks;
    private final ProductionService production;
    private final ObjectMapper mapper;

    public JobService(JobStore store, FactSheetService factSheets, ScriptService scripts, CheckService checks,
                      ProductionService production,
                      ObjectMapper mapper) {
        this.store = store;
        this.factSheets = factSheets;
        this.scripts = scripts;
        this.checks = checks;
        this.production = production;
        this.mapper = mapper;
    }

    public Job create(String topicDescription, String learningObjective, String role) {
        Job job = new Job();
        job.id = UUID.randomUUID().toString().substring(0, 8);
        job.topicDescription = topicDescription.trim();
        job.learningObjective = learningObjective.trim();
        job.role = role.trim();
        job.log("Job created");
        return store.save(job);
    }

    public Job get(String id) {
        return store.find(id).orElseThrow(() -> new JobNotFoundException(id));
    }

    public List<Job> list() {
        return store.all();
    }

    /** Step 2. */
    public Job buildFacts(String id, String sourceDocuments) {
        Job job = get(id);
        synchronized (job) {
            return run(job, "Build fact sheet", j -> {
                factSheets.build(j, sourceDocuments);
                j.status = JobStatus.FACTS_REVIEW;
                j.log("Fact sheet built: " + j.factSheet.size() + " draft facts"
                        + (sourceDocuments != null && !sourceDocuments.isBlank() ? " (from pasted documents)" : " (web search)"));
            });
        }
    }

    /** Loads the Appendix B fact sheet so Prompt 1 and Prompt 2 can be tested without a search. */
    public Job loadSampleFacts(String id) {
        Job job = get(id);
        synchronized (job) {
            try (var in = new ClassPathResource("sample-facts.json").getInputStream()) {
                job.factSheet = mapper.readValue(in, new TypeReference<List<Fact>>() { });
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            job.factNotes = null;
            job.groundingSources = new ArrayList<>();
            resetFromFacts(job);
            job.log("Loaded the Appendix B sample fact sheet (7 draft facts)");
            return store.save(job);
        }
    }

    /** A person's review: edit wording, approve, reject, add. Any change throws away the script written from the old facts. */
    public Job saveFacts(String id, List<Fact> incoming) {
        Job job = get(id);
        synchronized (job) {
            Set<String> used = new HashSet<>();
            int next = 1;
            for (Fact f : incoming) {
                if (f == null || f.fact() == null || f.fact().isBlank()
                        || f.status() == null || !f.status().matches("draft|approved|rejected")) {
                    throw new BusinessRuleException(
                            "Every fact needs wording and a status of draft, approved or rejected.");
                }
                if (f.id() != null && !f.id().isBlank()) {
                    if (!used.add(f.id())) {
                        throw new BusinessRuleException("Two facts share the id " + f.id() + ".");
                    }
                }
            }
            List<Fact> cleaned = new ArrayList<>();
            for (Fact f : incoming) {
                String factId = f.id();
                if (factId == null || factId.isBlank()) {
                    while (used.contains("F" + next)) {
                        next++;
                    }
                    factId = "F" + next;
                    used.add(factId);
                }
                cleaned.add(new Fact(factId, f.fact().trim(), f.source(), f.status(), f.conditions(), f.inForce()));
            }
            boolean changed = !cleaned.equals(job.factSheet);
            job.factSheet = cleaned;
            if (changed) {
                resetFromFacts(job);
                job.log("Fact sheet saved: " + cleaned.stream().filter(Fact::isApproved).count() + " of "
                        + cleaned.size() + " approved");
            }
            return store.save(job);
        }
    }

    /** Step 3. */
    public Job writeScript(String id, boolean useCheckFeedback) {
        Job job = get(id);
        synchronized (job) {
            List<String> feedback = useCheckFeedback ? CheckService.feedbackFrom(job.checkReport) : List.of();
            return run(job, "Write script", j -> scripts.write(j, feedback));
        }
    }

    /** Step 4. */
    public Job checkScript(String id) {
        Job job = get(id);
        synchronized (job) {
            return run(job, "Check script", checks::check);
        }
    }

    /** Human approval unlocks the production workspace. Needs all code checks and Prompt 2 to have passed. */
    public Job approveScript(String id) {
        return approveScript(id, "by a person");
    }

    /** @param how completes "Script approved ..." in the job's log. */
    public Job approveScript(String id, String how) {
        Job job = get(id);
        synchronized (job) {
            if (job.script == null || job.checkReport == null || !job.checkReport.passed()) {
                throw new BusinessRuleException(
                        "The script can only be approved after all code checks and Prompt 2 have passed.");
            }
            job.approvedAt = Instant.now();
            production.prepare(job);
            job.log("Script approved " + how + ". Production workspace is ready.");
            return store.save(job);
        }
    }

    public Job prepareProduction(String id) {
        Job job = get(id);
        synchronized (job) {
            production.prepare(job);
            return store.save(job);
        }
    }

    public Job generateHindi(String id) {
        Job job = get(id);
        synchronized (job) {
            production.generateHindi(job);
            return store.save(job);
        }
    }

    public Job generateImages(String id) {
        Job job = get(id);
        synchronized (job) {
            production.generateImages(job);
            return store.save(job);
        }
    }

    public Job generateOmniVideo(String id) {
        Job job = get(id);
        synchronized (job) {
            if (!production.hasIllustrations(job)) {
                production.generateImages(job);
                store.save(job); // Keep the paid-for illustrations even if a later step fails.
            }
            if (!production.hasFittingOmniVoice(job)) {
                production.generateOmniVoice(job);
                store.save(job); // Keep the paid-for voice even if the video step fails.
            }
            production.generateOmniVideo(job);
            return store.save(job);
        }
    }

    public Job generateIllustratedVideo(String id) {
        Job job = get(id);
        synchronized (job) {
            if (!production.hasIllustrations(job)) {
                production.generateImages(job);
                store.save(job); // Keep the paid-for illustrations even if a later step fails.
            }
            if (!production.hasTimedEnglishVoice(job)) {
                production.generateVoice(job, "english");
                store.save(job); // Keep the paid-for voice even if the video step fails.
            }
            production.generateIllustratedVideo(job);
            return store.save(job);
        }
    }

    public Job generateOmniVoice(String id) {
        Job job = get(id);
        synchronized (job) {
            production.generateOmniVoice(job);
            return store.save(job);
        }
    }

    public Job publishProduction(String id) {
        Job job = get(id);
        synchronized (job) {
            production.publish(job);
            return store.save(job);
        }
    }

    public Job generateVoice(String id, String language) {
        Job job = get(id);
        synchronized (job) {
            production.generateVoice(job, language);
            return store.save(job);
        }
    }

    private void resetFromFacts(Job job) {
        job.script = null;
        job.checkReport = null;
        job.scriptAttempts = 0;
        job.approvedAt = null;
        job.production = null;
        job.error = null;
        job.status = JobStatus.FACTS_REVIEW;
    }

    /**
     * Runs one step. Model-service failures that outlast their retries mark the job "failed" with the reason;
     * rule violations (e.g. no approved facts) leave the state alone and just report back.
     */
    private Job run(Job job, String step, Consumer<Job> action) {
        JobStatus before = job.status;
        try {
            job.error = null;
            action.accept(job);
            return store.save(job);
        } catch (GeminiException e) {
            log.error("{} failed for job {}: {}", step, job.id, e.getMessage());
            if (!e.isNotConfigured()) {
                job.status = JobStatus.FAILED;
                job.error = step + ": " + e.getMessage();
                job.log(job.error);
            } else {
                job.status = before;
            }
            store.save(job);
            throw e;
        } catch (BusinessRuleException e) {
            job.status = before;
            store.save(job);
            throw e;
        }
    }
}
