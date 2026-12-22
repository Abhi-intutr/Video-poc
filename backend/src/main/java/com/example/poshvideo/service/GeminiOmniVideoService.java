package com.example.poshvideo.service;

import com.example.poshvideo.config.GeminiOmniProperties;
import com.example.poshvideo.config.GeminiProperties;
import com.example.poshvideo.gemini.GeminiException;
import com.example.poshvideo.model.Job;
import com.example.poshvideo.model.Production;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/** Animates the scene illustrations into a 15-second MP4 with Gemini Omni, then lays the ElevenLabs voice over it. */
@Service
public class GeminiOmniVideoService {

    private static final int MAX_REFERENCE_IMAGES = 6; // Omni API limit

    private final GeminiProperties geminiProps;
    private final GeminiOmniProperties props;
    private final ObjectMapper mapper;
    private final VoiceMuxer muxer;
    private final RestClient rest;
    private final UsageMeter meter;

    public GeminiOmniVideoService(GeminiProperties geminiProps, GeminiOmniProperties props, ObjectMapper mapper,
                                  VoiceMuxer muxer, UsageMeter meter) {
        this.meter = meter;
        this.geminiProps = geminiProps;
        this.props = props;
        this.mapper = mapper;
        this.muxer = muxer;
        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build());
        factory.setReadTimeout(Duration.ofSeconds(props.readTimeoutSeconds()));
        this.rest = RestClient.builder().requestFactory(factory).baseUrl(geminiProps.baseUrl()).build();
    }

    public GeneratedVideo generate(Job job) {
        if (!geminiProps.hasApiKey()) {
            throw new GeminiException("GEMINI_API_KEY is not set. Put it in backend/.env and restart.", true, null);
        }
        if (job.production == null || job.production.englishNarration == null
                || job.production.englishNarration.isBlank()) {
            throw new BusinessRuleException("Prepare production before generating the Gemini Omni video.");
        }
        if (job.production.omniAudioBase64 == null || job.production.omniAudioBase64.isBlank()) {
            throw new BusinessRuleException("Generate the 15-second ElevenLabs voice before generating the synchronized video.");
        }

        muxer.verifyAvailable(); // Before spending credits on a video that could not be finished.

        ObjectNode body = mapper.createObjectNode();
        body.put("model", props.model());
        body.put("store", false);
        ArrayNode input = body.putArray("input");
        for (Production.SceneAsset scene : illustratedScenes(job)) {
            input.addObject().put("type", "image").put("data", scene.illustrationBase64())
                    .put("mime_type", scene.illustrationMimeType() == null ? "image/png" : scene.illustrationMimeType());
        }
        input.addObject().put("type", "text").put("text", prompt(job));
        body.putObject("response_format")
                .put("type", "video")
                .put("aspect_ratio", props.aspectRatio())
                .put("resolution", props.resolution())
                .put("duration", props.duration());

        try {
            JsonNode response = rest.post()
                    .uri("/interactions")
                    .header("x-goog-api-key", geminiProps.apiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
            JsonNode interaction = response != null && response.has("interaction")
                    ? response.path("interaction") : response;
            for (JsonNode step : interaction.path("steps")) {
                for (JsonNode part : step.path("content")) {
                    if ("video".equals(part.path("type").asText()) || part.path("mime_type").asText("").startsWith("video/")) {
                        String data = part.path("data").asText("");
                        if (!data.isBlank()) {
                            meter.video(interaction, 15);
                            return new GeneratedVideo(muxer.replaceAudio(data, job.production.omniAudioBase64),
                                    "video/mp4", props.model());
                        }
                    }
                }
            }
            throw new GeminiException("Gemini Omni completed without returning inline MP4 video.");
        } catch (HttpStatusCodeException e) {
            throw new GeminiException("Gemini Omni returned HTTP " + e.getStatusCode().value() + ". "
                    + providerMessage(e.getResponseBodyAsString()), false, e);
        } catch (ResourceAccessException e) {
            throw new GeminiException("Could not reach Gemini Omni: " + e.getMessage(), false, e);
        }
    }

    /** The scenes whose illustrations are sent, in the order the prompt numbers them. */
    static List<Production.SceneAsset> illustratedScenes(Job job) {
        return job.production.scenes == null ? List.of() : job.production.scenes.stream()
                .filter(scene -> scene.illustrationBase64() != null && !scene.illustrationBase64().isBlank())
                .limit(MAX_REFERENCE_IMAGES)
                .toList();
    }

    /** Timed shots, each animating one of the illustrations, so the visuals change with the voice. */
    static String prompt(Job job) {
        List<Production.SceneAsset> scenes = illustratedScenes(job);
        StringBuilder shots = new StringBuilder();
        for (ShotPlanner.Shot shot : ShotPlanner.plan(job.production.omniVoiceCues, scenes, 15)) {
            shots.append(String.format(Locale.ROOT, "[%.1f-%.1fs] ", shot.from(), shot.to()));
            if (shot.scene() == null) {
                shots.append("Illustrate this idea in the style of the images: ").append(shot.spoken());
            } else {
                shots.append("Animate image ").append(scenes.indexOf(shot.scene()) + 1).append(" (")
                        .append(shot.scene().imagePrompt()).append(") while the narrator says: ").append(shot.spoken());
            }
            shots.append('\n');
        }
        return "Bring the supplied illustrations to life as a polished 15-second educational workplace video. Each image is "
                + "the finished artwork for one shot, numbered in the order supplied. Keep its composition, characters, "
                + "colours and 2D style as drawn, fill the whole frame, and add gentle natural motion: people move "
                + "slightly, icons float or appear, and the camera drifts slowly. Show only one image at a time. "
                + "A voiceover is added later, so cut to the next shot exactly at these times:\n" + shots
                + "Do not add maps, flags or symbols that are not in the images. Never depict harassment, unwanted "
                + "touching, distress or rude hand gestures, including on signs and icons. No dialogue: characters do "
                + "not speak or move their lips. No captions, logos, or readable text.";
    }

    private String providerMessage(String body) {
        try {
            JsonNode parsed = mapper.readTree(body);
            String message = parsed.path("error").path("message").asText("");
            return message.isBlank() ? "Check that the Gemini API key has billing and Gemini Omni access." : message;
        } catch (Exception ignored) {
            return "Check that the Gemini API key has billing and Gemini Omni access.";
        }
    }

    public record GeneratedVideo(String base64, String mimeType, String model) {
    }
}
