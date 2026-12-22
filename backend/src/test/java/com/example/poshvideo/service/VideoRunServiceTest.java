package com.example.poshvideo.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.poshvideo.TestData;
import com.example.poshvideo.config.PipelineProperties;
import com.example.poshvideo.config.PricingProperties;
import com.example.poshvideo.gemini.GeminiException;
import com.example.poshvideo.model.CheckReport;
import com.example.poshvideo.model.CheckReport.Prompt2Result;
import com.example.poshvideo.model.Job;
import com.example.poshvideo.model.JobStatus;
import com.example.poshvideo.model.Production;
import com.example.poshvideo.model.RunStep;
import com.example.poshvideo.model.RunStep.Key;
import com.example.poshvideo.model.RunStep.State;
import com.example.poshvideo.store.JobStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VideoRunServiceTest {

    @TempDir Path dir;

    private final ScriptService scripts = mock(ScriptService.class);
    private final CheckService checks = mock(CheckService.class);
    private final ProductionService production = mock(ProductionService.class);
    private final UsageMeter meter = new UsageMeter(new PricingProperties(1, 1, 0.04, 1, 12, 5792, 0.08));
    private JobStore store;
    private VideoRunService runs;
    private int failingChecks;

    @BeforeEach
    void setUp() throws Exception {
        Files.createDirectories(dir.resolve("jobs"));
        var props = new PipelineProperties(dir.toString(), "plain", 2);
        var mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        store = new JobStore(mapper, props);
        var jobs = new JobService(store, mock(FactSheetService.class), scripts, checks, production, mapper);
        runs = new VideoRunService(jobs, store, props, meter, Runnable::run);

        doAnswer(i -> {
            Job job = i.getArgument(0);
            job.script = TestData.goodScript();
            job.scriptAttempts = 1;
            job.status = JobStatus.SCRIPT_REVIEW;
            job.checkReport = report(true, false);
            return null;
        }).when(scripts).write(any(), any());
        doAnswer(i -> {
            ((Job) i.getArgument(0)).checkReport = report(true, failingChecks-- <= 0);
            return null;
        }).when(checks).check(any());
        doAnswer(i -> {
            Job job = i.getArgument(0);
            job.production = new Production();
            job.production.scenes = List.of();
            return null;
        }).when(production).prepare(any());
        doAnswer(i -> {
            meter.voice(1000);
            return null;
        }).when(production).generateOmniVoice(any());
        when(production.hasIllustrations(any())).thenReturn(true);
        when(production.hasFittingOmniVoice(any())).thenReturn(true);
    }

    @Test
    void runsEveryStepAndRecordsUsage() {
        Job job = start();
        assertTrue(job.runSteps.stream().allMatch(s -> s.status() == State.DONE), job.runSteps.toString());
        assertTrue(job.factSheet.stream().allMatch(f -> f.isApproved()));
        assertEquals(1000, step(job, Key.VOICE).characters());
        assertEquals(0.08, step(job, Key.VOICE).costUsd(), 1e-9);
        assertEquals(0, step(job, Key.VIDEO).characters());
        assertTrue(job.log.stream().anyMatch(l -> l.contains("approved automatically")));
    }

    @Test
    void rewritesAfterAFailedCheck() {
        failingChecks = 1;
        Job job = start();
        assertEquals("Passed after 1 rewrite", step(job, Key.CHECK).detail());
        verify(scripts, times(2)).write(any(), any());
    }

    @Test
    void stopsBeforePaidMediaWhenTheCheckKeepsFailing() {
        failingChecks = 3;
        Job job = start();
        assertEquals(State.FAILED, step(job, Key.CHECK).status());
        assertEquals(State.WAITING, step(job, Key.ILLUSTRATIONS).status());
        verify(scripts, times(3)).write(any(), any());
        verify(production, never()).generateImages(any());

        // Retrying writes a new script instead of asking for a second opinion on the rejected one.
        runs.retry(job.id);
        verify(scripts, times(4)).write(any(), any());
        assertEquals(State.DONE, step(job, Key.VIDEO).status());
    }

    @Test
    void retryContinuesFromTheFailedStep() {
        doThrow(new GeminiException("busy")).doNothing().when(production).generateOmniVideo(any());
        Job job = start();
        assertEquals("busy", step(job, Key.VIDEO).error());

        runs.retry(job.id);
        assertEquals(State.DONE, step(job, Key.VIDEO).status());
        verify(scripts, times(1)).write(any(), any());
        assertThrows(BusinessRuleException.class, () -> runs.retry(job.id));
    }

    @Test
    void aRestartTurnsUnfinishedRunsIntoRetryableFailures() {
        Job job = start();
        job.runSteps = job.runSteps.stream().map(s -> s.key() == Key.VIDEO ? s.running() : s).toList();
        runs.markInterruptedRuns();
        assertEquals(State.FAILED, step(job, Key.VIDEO).status());
    }

    @Test
    void refusesASheetWithOnlyRejectedFacts() {
        var rejected = TestData.approvedFacts().stream().map(f -> f.withStatus("rejected")).toList();
        assertThrows(BusinessRuleException.class, () -> runs.start("t", "o", "employee", rejected));
        assertTrue(store.all().isEmpty());
    }

    private Job start() {
        return runs.start("topic", "objective", "employee", TestData.approvedFacts());
    }

    private static RunStep step(Job job, Key key) {
        return job.runSteps.stream().filter(s -> s.key() == key).findFirst().orElseThrow();
    }

    private static CheckReport report(boolean code, boolean passed) {
        return new CheckReport(List.of(), code, new Prompt2Result("x", List.of(), passed, List.of()), passed, passed,
                Instant.now());
    }
}
