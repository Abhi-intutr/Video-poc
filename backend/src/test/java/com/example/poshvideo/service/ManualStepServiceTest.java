package com.example.poshvideo.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import com.example.poshvideo.TestData;
import com.example.poshvideo.config.PipelineProperties;
import com.example.poshvideo.config.PricingProperties;
import com.example.poshvideo.gemini.GeminiException;
import com.example.poshvideo.model.CheckReport;
import com.example.poshvideo.model.CheckReport.Prompt2Result;
import com.example.poshvideo.model.Job;
import com.example.poshvideo.model.JobStatus;
import com.example.poshvideo.model.Production;
import com.example.poshvideo.model.Production.SceneAsset;
import com.example.poshvideo.model.Production.VoiceCue;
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
import org.mockito.Mockito;

/** Steps run with the step-by-step buttons show their time and cost in the audit. */
class ManualStepServiceTest {

    @TempDir Path dir;

    private final ScriptService scripts = mock(ScriptService.class);
    private final CheckService checks = mock(CheckService.class);
    private final ProductionService production = mock(ProductionService.class);
    private final UsageMeter meter = new UsageMeter(new PricingProperties(1, 1, 0.04, 1, 12, 5792, 0.08));
    private JobService jobs;
    private ManualStepService manual;
    private Job job;
    private boolean checkPasses = true;

    @BeforeEach
    void setUp() throws Exception {
        Files.createDirectories(dir.resolve("jobs"));
        var mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        var store = new JobStore(mapper, new PipelineProperties(dir.toString(), "plain", 2));
        jobs = new JobService(store, mock(FactSheetService.class), scripts, checks, production, mapper);
        manual = new ManualStepService(jobs, production, store, meter);
        Mockito.when(production.hasIllustrations(any())).thenCallRealMethod();
        Mockito.when(production.hasTimedEnglishVoice(any())).thenCallRealMethod();

        doAnswer(i -> {
            meter.voice(1000); // Stands in for any paid call: $0.08.
            job.script = TestData.goodScript();
            job.scriptAttempts = 1;
            job.status = JobStatus.SCRIPT_REVIEW;
            job.checkReport = new CheckReport(List.of(), true, null, null, false, Instant.now());
            return null;
        }).when(scripts).write(any(), any());
        doAnswer(i -> {
            meter.voice(500);
            job.checkReport = new CheckReport(List.of(), true, new Prompt2Result("x", List.of(), checkPasses, List.of()),
                    checkPasses, checkPasses, Instant.now());
            return null;
        }).when(checks).check(any());
        doAnswer(i -> {
            job.production = new Production();
            job.production.scenes = List.of(new SceneAsset(1, "n", "p", "s", 4, null, null));
            return null;
        }).when(production).prepare(any());
        doAnswer(i -> {
            meter.voice(2000);
            job.production.scenes = List.of(new SceneAsset(1, "n", "p", "s", 4, "aW1n", "image/png"));
            job.production.illustratedVideoBase64 = null;
            return null;
        }).when(production).generateImages(any());
        doAnswer(i -> {
            meter.voice(900);
            job.production.englishAudioBase64 = "bXAz";
            job.production.englishVoiceCues = List.of(new VoiceCue("n", 0, 1));
            job.production.illustratedVideoBase64 = null;
            return null;
        }).when(production).generateVoice(any(), any());
        doAnswer(i -> {
            job.production.illustratedVideoBase64 = "bXA0";
            return null;
        }).when(production).generateIllustratedVideo(any());

        job = jobs.create("topic", "objective", "employee");
    }

    @Test
    void recordsEachStepWithoutLookingLikeARunningVideo() {
        manual.saveFacts(job.id, TestData.approvedFacts());
        manual.writeScript(job.id, false);

        assertEquals("7 of 7 facts approved by a person", step(Key.FACTS).detail());
        assertEquals(State.DONE, step(Key.SCRIPT).status());
        assertEquals(1000, step(Key.SCRIPT).characters());
        assertEquals(0.08, step(Key.SCRIPT).costUsd(), 1e-9);
        assertNotNull(step(Key.SCRIPT).startedAt());
        assertEquals(State.NOT_STARTED, step(Key.CHECK).status());
        assertFalse(VideoRunService.isActive(job));
    }

    @Test
    void approvingKeepsTheTimeAndCostOfTheCheck() {
        script();
        manual.checkScript(job.id);
        RunStep checked = step(Key.CHECK);
        manual.approveScript(job.id);
        assertEquals("Passed, approved by a person", step(Key.CHECK).detail());
        assertEquals(checked.startedAt(), step(Key.CHECK).startedAt());
        assertEquals(checked.finishedAt(), step(Key.CHECK).finishedAt());
        assertEquals(checked.costUsd(), step(Key.CHECK).costUsd(), 1e-9);
    }

    @Test
    void aRejectedScriptShowsAsAFailedCheckAndANewScriptClearsIt() {
        script();
        checkPasses = false;
        manual.checkScript(job.id);
        assertEquals(State.FAILED, step(Key.CHECK).status());
        assertEquals(State.DONE, step(Key.SCRIPT).status());

        manual.writeScript(job.id, true);
        assertEquals(State.NOT_STARTED, step(Key.CHECK).status());
        assertEquals(0.16, step(Key.SCRIPT).costUsd(), 1e-9); // Both scripts were paid for.
        assertEquals(0.04, step(Key.CHECK).costUsd(), 1e-9);
    }

    @Test
    void makingTheVideoRecordsTheMissingPicturesAndVoiceAsTheirOwnSteps() {
        approved();
        manual.illustratedVideo(job.id);
        assertEquals(2000, step(Key.ILLUSTRATIONS).characters());
        assertEquals(900, step(Key.VOICE).characters());
        assertEquals(State.DONE, step(Key.VIDEO).status());
        assertEquals(0, step(Key.VIDEO).costUsd(), 1e-9);

        manual.voice(job.id, "english"); // A new voice removes the video.
        assertEquals(State.NOT_STARTED, step(Key.VIDEO).status());
        assertEquals(1800, step(Key.VOICE).characters());
    }

    @Test
    void extraVersionsGetTheirOwnRowAndNeverBlockTheVideo() {
        approved();
        manual.illustratedVideo(job.id);
        doAnswer(i -> {
            meter.voice(100);
            throw new GeminiException("busy");
        }).when(production).generateHindi(any());
        assertThrows(GeminiException.class, () -> manual.hindi(job.id));
        assertEquals("busy", step(Key.HINDI).error());
        assertEquals(0.008, step(Key.HINDI).costUsd(), 1e-9);
        assertEquals(State.DONE, step(Key.VIDEO).status());
        assertFalse(VideoRunService.isActive(job));
    }

    @Test
    void aRefusedClickThatCostNothingChangesNothing() {
        script();
        List<RunStep> before = job.runSteps;
        assertThrows(BusinessRuleException.class, () -> manual.approveScript(job.id));
        assertEquals(before, job.runSteps);
    }

    @Test
    void refusesWhileTheVideoIsBeingMadeInTheBackground() {
        script();
        job.runSteps = job.runSteps.stream().map(s -> s.key() == Key.CHECK ? s.running() : s).toList();
        assertTrue(VideoRunService.isActive(job));
        assertThrows(BusinessRuleException.class, () -> manual.checkScript(job.id));
        assertEquals(State.RUNNING, step(Key.CHECK).status());
    }

    @Test
    void aStepByHandAfterAFailedRunDoesNotLookActive() {
        approved();
        job.runSteps = job.runSteps.stream().map(s -> switch (s.key()) {
            case ILLUSTRATIONS -> s.failed("down");
            case VOICE, VIDEO -> s.reset();
            default -> s;
        }).toList();
        manual.images(job.id);
        assertEquals(State.DONE, step(Key.ILLUSTRATIONS).status());
        assertEquals(State.NOT_STARTED, step(Key.VOICE).status());
        assertFalse(VideoRunService.isActive(job));
    }

    private void script() {
        manual.saveFacts(job.id, TestData.approvedFacts());
        manual.writeScript(job.id, false);
    }

    private void approved() {
        script();
        manual.checkScript(job.id);
        manual.approveScript(job.id);
    }

    private RunStep step(Key key) {
        return job.runSteps.stream().filter(s -> s.key() == key).findFirst().orElseThrow();
    }
}
