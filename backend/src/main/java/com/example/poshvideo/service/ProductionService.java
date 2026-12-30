package com.example.poshvideo.service;

import com.example.poshvideo.config.GeminiProperties;
import com.example.poshvideo.gemini.GeminiClient;
import com.example.poshvideo.gemini.GeminiClient.GeminiRequest;
import com.example.poshvideo.gemini.GeminiHttpClient;
import com.example.poshvideo.model.Job;
import com.example.poshvideo.model.JobStatus;
import com.example.poshvideo.model.Production;
import com.example.poshvideo.model.Script;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Creates the post-approval production package. Rendering providers can replace the local previews later. */
@Service
public class ProductionService {

    /** The Omni clip is 15 seconds, so speech past this point would be cut off. */
    static final double MAX_OMNI_VOICE_SECONDS = 14.8;
    private static final int OMNI_VOICE_WORDS = 31;
    private static final int MAX_OMNI_VOICE_ATTEMPTS = 3;

    private final GeminiClient gemini;
    private final GeminiProperties geminiProps;
    private final GeminiImageService images;
    private final ElevenLabsTtsService elevenLabs;
    private final GeminiOmniVideoService omniVideo;
    private final IllustratedVideoRenderer illustratedVideo;
    private final ObjectMapper mapper;

    public ProductionService(GeminiClient gemini, GeminiProperties geminiProps,
                             GeminiImageService images,
                             ElevenLabsTtsService elevenLabs,
                             GeminiOmniVideoService omniVideo,
                             IllustratedVideoRenderer illustratedVideo,
                             ObjectMapper mapper) {
        this.gemini = gemini;
        this.geminiProps = geminiProps;
        this.images = images;
        this.elevenLabs = elevenLabs;
        this.omniVideo = omniVideo;
        this.illustratedVideo = illustratedVideo;
        this.mapper = mapper;
    }

    /** Builds the English narration, illustration storyboard and animation timing without an external renderer. */
    public void prepare(Job job) {
        Script script = approvedScript(job);
        List<Production.SceneAsset> scenes = new ArrayList<>();
        List<String> narration = new ArrayList<>();
        int totalSeconds = 0;
        for (Script.Scene scene : script.scenes()) {
            String sceneNarration = scene.lines() == null ? "" : scene.lines().stream()
                    .map(Script.Line::text)
                    .filter(t -> t != null && !t.isBlank())
                    .reduce((a, b) -> a + " " + b)
                    .orElse("");
            // At roughly 2.5 spoken words per second, 75–140 words produces a 30–56 second narration.
            // Keep a short scene floor without adding padding that could push the preview beyond 60 seconds.
            int duration = Math.max(4, (int) Math.ceil(wordCount(sceneNarration) / 2.5));
            totalSeconds += duration;
            narration.add(sceneNarration);
            scenes.add(new Production.SceneAsset(scene.scene(), sceneNarration, scene.imagePrompt(),
                    storyboardSvg(scene.scene(), scene.onScreenText() == null ? null : scene.onScreenText().text()),
                    duration, null, null));
        }

        Production production = job.production == null ? new Production() : job.production;
        production.englishNarration = String.join(" ", narration);
        production.englishVoiceNote = "Generate the narration with the configured ElevenLabs voice.";
        production.englishAudioBase64 = null;
        production.englishAudioMimeType = null;
        production.englishVoiceSpeaker = null;
        production.englishVoiceModel = null;
        production.englishAudioGeneratedAt = null;
        production.englishVoiceCues = null;
        clearIllustratedVideo(production);
        production.scenes = scenes;
        production.totalDurationSeconds = totalSeconds;
        production.preparedAt = Instant.now();
        production.hindiNarration = null;
        production.hindiGeneratedAt = null;
        production.hindiAudioBase64 = null;
        production.hindiAudioMimeType = null;
        production.hindiVoiceSpeaker = null;
        production.hindiVoiceModel = null;
        production.hindiAudioGeneratedAt = null;
        production.omniVideoBase64 = null;
        production.omniVideoMimeType = null;
        production.omniVideoModel = null;
        production.omniVideoGeneratedAt = null;
        production.omniNarration = null;
        production.omniAudioBase64 = null;
        production.omniAudioMimeType = null;
        production.omniVoiceSpeaker = null;
        production.omniVoiceModel = null;
        production.omniAudioGeneratedAt = null;
        production.omniVoiceCues = null;
        job.production = production;
        job.status = JobStatus.PRODUCING;
        job.log("Production package prepared: English voice script, illustrations and animation storyboard");
    }

    /** True when every scene has a generated illustration for the video to animate. */
    public boolean hasIllustrations(Job job) {
        return job.production != null && job.production.scenes != null && !job.production.scenes.isEmpty()
                && job.production.scenes.stream().allMatch(scene -> scene.illustrationBase64() != null);
    }

    public void generateImages(Job job) {
        approvedScript(job);
        if (job.production == null) {
            prepare(job);
        }
        boolean redoAll = hasIllustrations(job);
        List<Production.SceneAsset> generated = new ArrayList<>(job.production.scenes);
        for (int i = 0; i < generated.size(); i++) {
            Production.SceneAsset scene = generated.get(i);
            if (!redoAll && scene.illustrationBase64() != null) {
                continue; // Already paid for in an attempt that failed on a later scene.
            }
            String prompt = scene.imagePrompt() + " Create the visual without any text; it will be used as scene "
                    + scene.scene() + " in a short workplace learning video.";
            GeminiImageService.GeneratedImage image = images.generate(prompt);
            generated.set(i, new Production.SceneAsset(scene.scene(), scene.narration(), scene.imagePrompt(),
                    scene.illustrationSvg(), scene.durationSeconds(), image.base64(), image.mimeType()));
            job.production.scenes = new ArrayList<>(generated);
        }
        clearIllustratedVideo(job.production);
        job.log("Generated " + generated.size() + " real scene illustrations with Gemini");
    }

    public void generateOmniVideo(Job job) {
        approvedScript(job);
        if (job.production == null) {
            prepare(job);
        }
        GeminiOmniVideoService.GeneratedVideo video = omniVideo.generate(job);
        job.production.omniVideoBase64 = video.base64();
        job.production.omniVideoMimeType = video.mimeType();
        job.production.omniVideoModel = video.model();
        job.production.omniVideoGeneratedAt = Instant.now();
        job.log("Generated a 15-second MP4 from the scene illustrations with Gemini Omni and the ElevenLabs voice");
    }

    /** True when the full English voice is saved together with the time at which each sentence is spoken. */
    public boolean hasTimedEnglishVoice(Job job) {
        return job.production != null && job.production.englishAudioBase64 != null
                && job.production.englishVoiceCues != null && !job.production.englishVoiceCues.isEmpty();
    }

    /** Shows each illustration while its scene is spoken. Runs locally; needs the illustrations and the timed voice. */
    public void generateIllustratedVideo(Job job) {
        Script script = approvedScript(job);
        if (!hasIllustrations(job) || !hasTimedEnglishVoice(job)) {
            throw new BusinessRuleException("Generate the illustrations and the English voice before making the video.");
        }
        Production production = job.production;
        double[] starts = SceneTimer.starts(production.englishVoiceCues, production.scenes);
        List<IllustratedVideoRenderer.Slide> slides = new ArrayList<>();
        for (int i = 0; i < starts.length; i++) {
            Script.OnScreenText text = script.scenes().get(i).onScreenText();
            slides.add(new IllustratedVideoRenderer.Slide(production.scenes.get(i).illustrationBase64(),
                    text == null ? null : text.text(), starts[i]));
        }
        double seconds = voiceSeconds(production.englishAudioBase64);
        production.illustratedVideoBase64 = illustratedVideo.render(slides, production.englishAudioBase64, seconds);
        production.illustratedVideoMimeType = "video/mp4";
        production.illustratedVideoGeneratedAt = Instant.now();
        job.log(String.format(Locale.ROOT, "Made a %.0f-second MP4 from the illustrations and the English voice", seconds));
    }

    private static void clearIllustratedVideo(Production production) {
        production.illustratedVideoBase64 = null;
        production.illustratedVideoMimeType = null;
        production.illustratedVideoGeneratedAt = null;
    }

    /** True when there is a saved Omni narration that fits in the clip. */
    public boolean hasFittingOmniVoice(Job job) {
        if (job.production == null || job.production.omniAudioBase64 == null
                || job.production.omniVoiceCues == null || job.production.omniVoiceCues.isEmpty()) {
            return false;
        }
        double seconds = voiceSeconds(job.production.omniAudioBase64);
        return seconds > 0 && seconds <= MAX_OMNI_VOICE_SECONDS;
    }

    /** Writes and voices a short narration, measuring the audio and shortening the text until it fits the clip. */
    public void generateOmniVoice(Job job) {
        approvedScript(job);
        if (job.production == null) {
            prepare(job);
        }
        // An earlier narration that ran long is shortened rather than replaced with a different one.
        boolean tooLong = job.production.omniAudioBase64 != null && !hasFittingOmniVoice(job);
        String draft = tooLong ? job.production.omniNarration : null;
        int maxWords = OMNI_VOICE_WORDS;
        for (int attempt = 1; attempt <= MAX_OMNI_VOICE_ATTEMPTS; attempt++) {
            String narration = shortNarration(job.production.englishNarration, draft, maxWords);
            int words = wordCount(narration);
            draft = narration.isBlank() ? draft : narration;
            if (words < maxWords - 8 || words > maxWords) {
                continue; // Do not spend ElevenLabs credits on text that is the wrong length.
            }
            ElevenLabsTtsService.TimedVoice voice = elevenLabs.synthesizeTimed(narration, "english");
            double seconds = voiceSeconds(voice.audio().base64());
            if (seconds <= 0) {
                throw new ElevenLabsException("ElevenLabs returned audio that is not a readable MP3. Try again.", false, null);
            }
            if (seconds <= MAX_OMNI_VOICE_SECONDS) {
                saveOmniVoice(job.production, narration, voice.audio());
                job.production.omniVoiceCues = voice.cues();
                job.log(String.format(Locale.ROOT, "Generated a %.1f-second English ElevenLabs narration (%d words)",
                        seconds, words));
                return;
            }
            maxWords = Math.min(words - 1, (int) (words * 14.0 / seconds));
        }
        throw new BusinessRuleException("The narration could not be fitted into 15 seconds after "
                + MAX_OMNI_VOICE_ATTEMPTS + " attempts. Run it again.");
    }

    private String shortNarration(String approved, String draft, int maxWords) {
        String system = "Rewrite approved workplace-learning narration into a concise English voiceover for a 15-second video. "
                + "Use only the meaning and facts in the approved narration. Do not add facts, and do not make any "
                + "statement broader or stronger than the approved one. "
                + "Every sentence must be clear on its own: name the thing instead of using \"it\", \"this\" or \"they\". Return JSON only.";
        String user = "Return exactly {\"narration\":\"...\"}. Make the narration " + (maxWords - 3) + " to " + maxWords
                + " spoken words, never more than " + maxWords + ", with short natural sentences.\n<approved_narration>\n"
                + approved + "\n</approved_narration>"
                + (draft == null ? "" : "\nShorten or adjust this draft to the required word count, keeping its wording where possible."
                + "\n<draft>\n" + draft + "\n</draft>");
        String raw = gemini.generate(new GeminiRequest("omni-voice", geminiProps.scriptModel(), system, user, true, false)).text();
        try {
            return mapper.readTree(GeminiHttpClient.extractJson(raw)).path("narration").asText("").trim();
        } catch (JsonProcessingException e) {
            throw new BusinessRuleException("The 15-second narration generator returned invalid JSON. Run it again.");
        }
    }

    private static double voiceSeconds(String base64) {
        return Mp3Duration.seconds(Base64.getDecoder().decode(base64));
    }

    private static void saveOmniVoice(Production production, String narration, ElevenLabsTtsService.VoiceAudio audio) {
        production.omniNarration = narration;
        production.omniAudioBase64 = audio.base64();
        production.omniAudioMimeType = audio.mimeType();
        production.omniVoiceSpeaker = audio.voiceId();
        production.omniVoiceModel = audio.model();
        production.omniAudioGeneratedAt = Instant.now();
        production.omniVideoBase64 = null;
        production.omniVideoMimeType = null;
        production.omniVideoModel = null;
        production.omniVideoGeneratedAt = null;
    }

    public void generateVoice(Job job, String language) {
        approvedScript(job);
        if (job.production == null) {
            prepare(job);
        }
        String normalizedLanguage = language == null ? "" : language.trim().toLowerCase();
        String text = switch (normalizedLanguage) {
            case "english" -> job.production.englishNarration;
            case "hindi" -> job.production.hindiNarration;
            default -> throw new BusinessRuleException("Voice language must be english or hindi.");
        };
        if (text == null || text.isBlank()) {
            throw new BusinessRuleException("Generate the Hindi narration before creating Hindi audio.");
        }
        ElevenLabsTtsService.VoiceAudio audio;
        if ("english".equals(normalizedLanguage)) {
            ElevenLabsTtsService.TimedVoice voice = elevenLabs.synthesizeTimed(text, normalizedLanguage);
            audio = voice.audio();
            job.production.englishVoiceCues = voice.cues();
            clearIllustratedVideo(job.production);
        } else {
            audio = elevenLabs.synthesize(text, normalizedLanguage);
        }
        saveAudio(job.production, normalizedLanguage, audio.base64(), audio.mimeType(), audio.voiceId(), audio.model());
        job.log("ElevenLabs voice generated: " + normalizedLanguage + " (" + audio.voiceId() + ")");
    }

    private void saveAudio(Production production, String language, String base64, String mimeType,
                           String speaker, String model) {
        if ("english".equals(language)) {
            production.englishAudioBase64 = base64;
            production.englishAudioMimeType = mimeType;
            production.englishVoiceSpeaker = speaker;
            production.englishVoiceModel = model;
            production.englishAudioGeneratedAt = Instant.now();
        } else {
            production.hindiAudioBase64 = base64;
            production.hindiAudioMimeType = mimeType;
            production.hindiVoiceSpeaker = speaker;
            production.hindiVoiceModel = model;
            production.hindiAudioGeneratedAt = Instant.now();
        }
    }

    /** Uses Gemini only for the language conversion; the approved English script remains unchanged. */
    public void generateHindi(Job job) {
        approvedScript(job);
        if (job.production == null) {
            prepare(job);
        }
        String system = "You translate approved workplace learning narration into natural, plain Hindi. "
                + "Preserve meaning, numbers, scene order and do not add facts. Return JSON only.";
        String user = "Translate this narration into Hindi. Return exactly {\"narration\":\"...\"}.\n<narration>\n"
                + job.production.englishNarration + "\n</narration>";
        String raw = gemini.generate(new GeminiRequest("hindi", geminiProps.scriptModel(), system, user, true, false)).text();
        try {
            JsonNode parsed = mapper.readTree(GeminiHttpClient.extractJson(raw));
            String hindi = parsed.path("narration").asText("").trim();
            if (hindi.isBlank()) {
                throw new BusinessRuleException("The Hindi translator returned no narration.");
            }
            job.production.hindiNarration = hindi;
            job.production.hindiGeneratedAt = Instant.now();
            job.production.hindiAudioBase64 = null;
            job.production.hindiAudioMimeType = null;
            job.production.hindiVoiceSpeaker = null;
            job.production.hindiVoiceModel = null;
            job.production.hindiAudioGeneratedAt = null;
            job.log("Hindi narration generated");
        } catch (JsonProcessingException e) {
            throw new BusinessRuleException("The Hindi translator returned invalid JSON. Run it again.");
        }
    }

    public void publish(Job job) {
        approvedScript(job);
        if (job.production == null || job.production.scenes == null || job.production.englishNarration == null) {
            throw new BusinessRuleException("Prepare the production package before publishing.");
        }
        if (job.production.hindiNarration == null || job.production.hindiNarration.isBlank()) {
            throw new BusinessRuleException("Generate the Hindi narration before publishing.");
        }
        if (job.production.englishAudioBase64 == null || job.production.hindiAudioBase64 == null) {
            throw new BusinessRuleException("Generate both English and Hindi audio tracks before publishing.");
        }
        if (job.production.scenes.stream().anyMatch(scene -> scene.illustrationBase64() == null)) {
            throw new BusinessRuleException("Generate the real scene illustrations before publishing.");
        }
        job.production.publishedAt = Instant.now();
        job.production.publishUrl = "/api/jobs/" + job.id + "/production/package";
        job.status = JobStatus.PUBLISHED;
        job.log("Production package published locally");
    }

    private Script approvedScript(Job job) {
        if (job.script == null || !job.script.isOk() || job.checkReport == null || !job.checkReport.passed()) {
            throw new BusinessRuleException("Approve a script that has passed all checks before production.");
        }
        return job.script;
    }

    private static int wordCount(String text) {
        return text.isBlank() ? 0 : text.trim().split("\\s+").length;
    }

    private static String storyboardSvg(int scene, String onScreenText) {
        String safe = escapeXml(onScreenText == null || onScreenText.isBlank() ? "Scene " + scene : onScreenText);
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 640 360\">"
                + "<rect width=\"640\" height=\"360\" fill=\"#eef2ff\"/>"
                + "<circle cx=\"320\" cy=\"130\" r=\"64\" fill=\"#3b5bdb\" opacity=\".18\"/>"
                + "<rect x=\"180\" y=\"205\" width=\"280\" height=\"8\" rx=\"4\" fill=\"#3b5bdb\" opacity=\".55\"/>"
                + "<text x=\"320\" y=\"285\" text-anchor=\"middle\" font-family=\"Arial\" font-size=\"24\" fill=\"#1d2433\">"
                + safe + "</text></svg>";
    }

    private static String escapeXml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }
}
