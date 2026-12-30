package com.example.poshvideo.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.poshvideo.TestData;
import com.example.poshvideo.config.ElevenLabsProperties;
import com.example.poshvideo.config.GeminiProperties;
import com.example.poshvideo.config.PipelineProperties;
import com.example.poshvideo.config.PricingProperties;
import com.example.poshvideo.model.CheckReport;
import com.example.poshvideo.model.CheckReport.Prompt2Result;
import com.example.poshvideo.model.Fact;
import com.example.poshvideo.model.Job;
import com.example.poshvideo.model.JobStatus;
import com.example.poshvideo.model.Production;
import com.example.poshvideo.model.RunStep;
import com.example.poshvideo.model.RunStep.Key;
import com.example.poshvideo.model.RunStep.State;
import com.example.poshvideo.model.Script;
import com.example.poshvideo.store.JobStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What the audit records when the check fails, the server restarts or no fact is usable. */
class VideoRunServiceTest {

    @TempDir Path dir;

    private final ScriptService scripts = mock(ScriptService.class);
    private final CheckService checks = mock(CheckService.class);
    private final ProductionService production = mock(ProductionService.class);
    private JobStore store;
    private JobService jobs;
    private VideoRunService runs;
    private int failingChecks;

    @BeforeEach
    void setUp() throws Exception {
        Files.createDirectories(dir.resolve("jobs"));
        var props = new PipelineProperties(dir.toString(), "plain", 2);
        var mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        var gemini = mock(GeminiProperties.class);
        var elevenLabs = mock(ElevenLabsProperties.class);
        when(gemini.hasApiKey()).thenReturn(true);
        when(elevenLabs.hasApiKey()).thenReturn(true);
        when(elevenLabs.hasVoiceId()).thenReturn(true);
        store = new JobStore(mapper, props);
        jobs = new JobService(store, mock(FactSheetService.class), scripts, checks, production, mapper);
        runs = new VideoRunService(jobs, production, store, props, gemini, elevenLabs, mock(VoiceMuxer.class),
                new UsageMeter(new PricingProperties(1, 1, 0.04, 1, 12, 5792, 0.08)));

        doAnswer(i -> {
            Job job = i.getArgument(0);
            job.script = TestData.goodScript();
            job.scriptAttempts = 1;
            job.status = JobStatus.SCRIPT_REVIEW;
            job.checkReport = report(false);
            return null;
        }).when(scripts).write(any(), any());
        doAnswer(i -> {
            ((Job) i.getArgument(0)).checkReport = report(failingChecks-- <= 0);
            return null;
        }).when(checks).check(any());
        doAnswer(i -> {
            Job job = i.getArgument(0);
            job.production = new Production();
            job.production.scenes = List.of();
            return null;
        }).when(production).prepare(any());
        when(production.hasIllustrations(any())).thenReturn(true);
        when(production.hasTimedEnglishVoice(any())).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        runs.stop();
    }

    @Test
    void rewritesAfterAFailedCheck() throws Exception {
        failingChecks = 1;
        Job job = run(TestData.approvedFacts());
        assertEquals("Passed after 1 rewrite", step(job, Key.CHECK).detail());
        assertEquals(State.DONE, step(job, Key.VIDEO).status());
        assertTrue(job.log.stream().anyMatch(l -> l.contains("approved automatically")));
        verify(scripts, times(2)).write(any(), any());
    }

    @Test
    void stopsBeforePaidMediaWhenTheCheckKeepsFailing() throws Exception {
        failingChecks = 3;
        Job job = run(TestData.approvedFacts());
        assertEquals(State.FAILED, step(job, Key.CHECK).status());
        assertEquals(State.WAITING, step(job, Key.ILLUSTRATIONS).status());
        verify(production, never()).generateImages(any());

        // Retrying writes a new script instead of asking for a second opinion on the rejected one.
        runs.start(job.id);
        await(job);
        verify(scripts, times(4)).write(any(), any());
        assertEquals(State.DONE, step(job, Key.VIDEO).status());
    }

    @Test
    void aRestartTurnsUnfinishedRunsIntoRetryableFailures() throws Exception {
        Job job = run(TestData.approvedFacts());
        job.runSteps = job.runSteps.stream().map(s -> s.key() == Key.VIDEO ? s.running() : s).toList();
        runs.markInterruptedRuns();
        assertEquals(State.FAILED, step(job, Key.VIDEO).status());
        assertTrue(step(job, Key.VIDEO).error().contains("restarted"));
    }

    @Test
    void failsAtFactsWhenEveryFactIsRejected() throws Exception {
        Job job = run(TestData.approvedFacts().stream().map(f -> f.withStatus("rejected")).toList());
        assertEquals(State.FAILED, step(job, Key.FACTS).status());
        verify(scripts, never()).write(any(), any());
    }

    @Test
    void anUploadedFactSheetIsApprovedByTheButton() throws Exception {
        List<Fact> facts = new ArrayList<>(TestData.approvedFacts().stream().map(f -> f.withStatus("draft")).toList());
        facts.set(0, facts.get(0).withStatus("rejected"));
        Job job = runs.start("topic", "objective", "employee", facts);
        await(job);
        assertEquals("6 facts approved from the uploaded fact sheet, 1 rejected fact left out", step(job, Key.FACTS).detail());
        assertEquals(6, job.factSheet.stream().filter(Fact::isApproved).count());
        assertEquals(State.DONE, step(job, Key.VIDEO).status());
    }

    @Test
    void anUnusableFactSheetLeavesNoJobBehind() {
        List<Fact> rejected = TestData.approvedFacts().stream().map(f -> f.withStatus("rejected")).toList();
        List<Fact> sameId = List.of(TestData.approvedFacts().get(0), TestData.approvedFacts().get(0));
        assertThrows(BusinessRuleException.class, () -> runs.start("t", "o", "r", rejected));
        assertThrows(BusinessRuleException.class, () -> runs.start("t", "o", "r", sameId));
        assertTrue(jobs.list().isEmpty());
    }

    @Test
    void theAuditSaysWhatTheScriptLeftOut() {
        Script full = TestData.goodScript();
        Job job = jobs.create("topic", "objective", "employee");
        job.status = JobStatus.SCRIPT_REVIEW;
        job.scriptAttempts = 1;
        job.checkReport = report(true);
        job.script = full;
        assertEquals("Written in 1 attempt", VideoRunService.scriptResult(job));

        job.script = new Script(full.status(), full.title(), full.scenes(), full.wordCount(), full.factsUsed(),
                full.factsNotUsed(), List.of("Was the Act amended in 2024?"), full.conflicts(), full.notesForReviewer());
        assertEquals("Written in 1 attempt. Left out because the fact sheet doesn't cover it: Was the Act amended in 2024?",
                VideoRunService.scriptResult(job));
    }

    private Job run(List<Fact> facts) throws Exception {
        Job job = jobs.create("topic", "objective", "employee");
        jobs.saveFacts(job.id, facts);
        runs.start(job.id);
        await(job);
        return job;
    }

    private static void await(Job job) throws Exception {
        for (int i = 0; i < 1000; i++) {
            if (job.runSteps.stream().anyMatch(s -> s.status() == State.FAILED)
                    || job.runSteps.stream().allMatch(s -> s.status() == State.DONE)) {
                return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("The run did not finish: " + job.runSteps);
    }

    private static RunStep step(Job job, Key key) {
        return job.runSteps.stream().filter(s -> s.key() == key).findFirst().orElseThrow();
    }

    private static CheckReport report(boolean passed) {
        return new CheckReport(List.of(), true, new Prompt2Result("x", List.of(), passed, List.of()), passed, passed,
                Instant.now());
    }
}
