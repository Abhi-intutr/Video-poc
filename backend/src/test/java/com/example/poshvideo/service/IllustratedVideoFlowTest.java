package com.example.poshvideo.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.example.poshvideo.TestData;
import com.example.poshvideo.config.GeminiProperties;
import com.example.poshvideo.gemini.GeminiClient;
import com.example.poshvideo.model.CheckReport;
import com.example.poshvideo.model.Job;
import com.example.poshvideo.model.Production.VoiceCue;
import com.example.poshvideo.service.ElevenLabsTtsService.TimedVoice;
import com.example.poshvideo.service.ElevenLabsTtsService.VoiceAudio;
import com.example.poshvideo.service.GeminiImageService.GeneratedImage;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

class IllustratedVideoFlowTest {

    private final GeminiClient gemini = mock(GeminiClient.class);
    private final GeminiImageService images = mock(GeminiImageService.class);
    private final ElevenLabsTtsService tts = mock(ElevenLabsTtsService.class);
    private final GeminiOmniVideoService omni = mock(GeminiOmniVideoService.class);
    private final IllustratedVideoRenderer renderer = mock(IllustratedVideoRenderer.class);
    private final ProductionService service = new ProductionService(gemini, mock(GeminiProperties.class), images, tts,
            omni, renderer, new ObjectMapper());
    private final Job job = mock(Job.class);

    @BeforeEach
    void readyJob() {
        job.script = TestData.goodScript();
        job.checkReport = mock(CheckReport.class, RETURNS_DEEP_STUBS);
        when(job.checkReport.passed()).thenReturn(true);
        when(images.generate(anyString())).thenReturn(new GeneratedImage("aW1n", "image/png"));
        when(tts.synthesizeTimed(anyString(), anyString())).thenAnswer(call -> new TimedVoice(
                new VoiceAudio("bXAz", "audio/mpeg", "v", "m", "english"),
                List.of(new VoiceCue(call.getArgument(0), 0, 40))));
        when(renderer.render(any(), anyString(), anyDouble())).thenReturn("bXA0");
        service.generateImages(job);
    }

    @Test
    @SuppressWarnings("unchecked")
    void usesPicturesTextAndFullVoiceWithoutTheVideoModel() {
        assertFalse(service.hasTimedEnglishVoice(job));
        service.generateVoice(job, "english");
        assertTrue(service.hasTimedEnglishVoice(job));
        service.generateIllustratedVideo(job);

        assertEquals("bXA0", job.production.illustratedVideoBase64);
        ArgumentCaptor<List<IllustratedVideoRenderer.Slide>> slides = ArgumentCaptor.forClass(List.class);
        Mockito.verify(renderer).render(slides.capture(), anyString(), anyDouble());
        assertEquals(6, slides.getValue().size());
        assertEquals("Fine: up to ₹50,000", slides.getValue().get(4).text());
        assertNull(slides.getValue().get(0).text());
        verifyNoInteractions(omni, gemini);
    }

    @Test
    void newVoiceOrPicturesRemoveTheOldVideo() {
        service.generateVoice(job, "english");
        service.generateIllustratedVideo(job);
        service.generateImages(job);
        assertNull(job.production.illustratedVideoBase64);
        service.generateIllustratedVideo(job);
        service.generateVoice(job, "english");
        assertNull(job.production.illustratedVideoBase64);
        service.prepare(job);
        assertNull(job.production.englishVoiceCues);
    }
}
