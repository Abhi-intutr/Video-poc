package com.example.poshvideo.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.poshvideo.config.GeminiProperties;
import com.example.poshvideo.gemini.GeminiClient;
import com.example.poshvideo.model.Job;
import com.example.poshvideo.model.Production;
import com.example.poshvideo.model.Production.VoiceCue;
import com.example.poshvideo.service.ElevenLabsTtsService.TimedVoice;
import com.example.poshvideo.service.ElevenLabsTtsService.VoiceAudio;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OmniVoiceTest {

    private final GeminiClient gemini = mock(GeminiClient.class);
    private final ElevenLabsTtsService tts = mock(ElevenLabsTtsService.class);
    private final ProductionService service = new ProductionService(gemini, mock(GeminiProperties.class),
            mock(GeminiImageService.class), tts, mock(GeminiOmniVideoService.class),
            mock(IllustratedVideoRenderer.class), new ObjectMapper());
    private final Job job = mock(Job.class);

    @BeforeEach
    void approvedJob() {
        job.script = mock(com.example.poshvideo.model.Script.class);
        when(job.script.isOk()).thenReturn(true);
        job.checkReport = mock(com.example.poshvideo.model.CheckReport.class, RETURNS_DEEP_STUBS);
        when(job.checkReport.passed()).thenReturn(true);
        job.production = new Production();
        job.production.englishNarration = "approved";
    }

    @Test
    void measuresMp3Length() {
        assertEquals(10.0, Mp3Duration.seconds(mp3(10)), 0.03);
        assertEquals(0, Mp3Duration.seconds(new byte[500]));
    }

    @Test
    void shortensUntilTheAudioFits() {
        when(gemini.generate(any())).thenReturn(reply(31), reply(25));
        when(tts.synthesizeTimed(anyString(), anyString())).thenReturn(audio(17), audio(13));
        service.generateOmniVoice(job);
        assertEquals(25, job.production.omniNarration.split(" ").length);
        assertTrue(service.hasFittingOmniVoice(job));
    }

    @Test
    void keepsTheOldVoiceWhenNothingFits() {
        job.production.omniAudioBase64 = audio(17).audio().base64();
        job.production.omniNarration = "old";
        when(gemini.generate(any())).thenReturn(reply(31), reply(25), reply(20));
        when(tts.synthesizeTimed(anyString(), anyString())).thenReturn(audio(17));
        assertThrows(BusinessRuleException.class, () -> service.generateOmniVoice(job));
        assertEquals("old", job.production.omniNarration);
        verify(tts, times(3)).synthesizeTimed(anyString(), anyString());
    }

    @Test
    void sentenceTimesBecomeShotTimes() {
        ObjectMapper mapper = new ObjectMapper();
        var alignment = mapper.createObjectNode();
        var chars = alignment.putArray("characters");
        var starts = alignment.putArray("character_start_times_seconds");
        var ends = alignment.putArray("character_end_times_seconds");
        String text = "Hi. Bye.";
        for (int i = 0; i < text.length(); i++) {
            chars.add(text.substring(i, i + 1));
            starts.add((double) i);
            ends.add(i + 1.0);
        }
        List<VoiceCue> cues = ElevenLabsTtsService.sentenceCues(alignment);
        assertEquals(List.of(new VoiceCue("Hi.", 0, 3), new VoiceCue("Bye.", 4, 8)), cues);
        job.production.omniVoiceCues = cues;
        String prompt = GeminiOmniVideoService.prompt(job);
        assertTrue(prompt.contains("[0.0-4.0s] Illustrate this idea in the style of the images: Hi."));
        assertTrue(prompt.contains("[4.0-15.0s] Illustrate this idea in the style of the images: Bye."));
    }

    @Test
    void everyIllustrationGetsATimeSlotInOrder() {
        List<VoiceCue> cues = List.of(new VoiceCue("Harassment is banned.", 0, 5), new VoiceCue("Employers provide safety.", 6, 11),
                new VoiceCue("Attend awareness sessions.", 12, 14));
        job.production.omniVoiceCues = cues;
        job.production.scenes = List.of(scene(1, "Harassment is banned"), scene(2, "Employers provide safety"),
                scene(3, "Employers treat it seriously"), scene(4, "Awareness programmes"), scene(5, "Attend sessions"));
        var shots = ShotPlanner.plan(cues, job.production.scenes, 15);
        assertEquals(List.of(1, 2, 3, 4, 5), shots.stream().map(s -> s.scene().scene()).toList());
        assertEquals(List.of(0.0, 6.0, 9.0, 12.0, 13.5), shots.stream().map(ShotPlanner.Shot::from).toList());
        assertTrue(GeminiOmniVideoService.prompt(job).contains("[9.0-12.0s] Animate image 3 (picture 3)"));
        // Fewer pictures than sentences: the others are still covered.
        assertEquals(3, ShotPlanner.plan(cues, job.production.scenes.subList(3, 4), 15).size());
    }

    private static Production.SceneAsset scene(int number, String narration) {
        return new Production.SceneAsset(number, narration, "picture " + number, "", 5, "aW1n", "image/png");
    }

    private static GeminiClient.GeminiResponse reply(int words) {
        return new GeminiClient.GeminiResponse("{\"narration\":\"" + "word ".repeat(words).trim() + "\"}", List.of());
    }

    private static TimedVoice audio(double seconds) {
        return new TimedVoice(new VoiceAudio(Base64.getEncoder().encodeToString(mp3(seconds)), "audio/mpeg", "v", "m", "english"),
                List.of(new VoiceCue("word", 0, seconds)));
    }

    /** Silent 44.1 kHz, 128 kbps frames: 417 bytes each. */
    private static byte[] mp3(double seconds) {
        int frames = (int) Math.round(seconds * 44100 / 1152);
        byte[] out = new byte[frames * 417];
        for (int i = 0; i < frames; i++) {
            out[i * 417] = (byte) 0xff;
            out[i * 417 + 1] = (byte) 0xfb;
            out[i * 417 + 2] = (byte) 0x90;
        }
        return out;
    }
}
