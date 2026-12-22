package com.example.poshvideo.service;

import com.example.poshvideo.config.ElevenLabsProperties;
import com.example.poshvideo.model.Production.VoiceCue;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/** Calls ElevenLabs synchronous text-to-speech and returns MP3 audio for the browser. */
@Service
public class ElevenLabsTtsService {

    private final ElevenLabsProperties props;
    private final ObjectMapper mapper;
    private final RestClient rest;
    private final UsageMeter meter;

    public ElevenLabsTtsService(ElevenLabsProperties props, ObjectMapper mapper, UsageMeter meter) {
        this.meter = meter;
        this.props = props;
        this.mapper = mapper;
        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build());
        factory.setReadTimeout(Duration.ofSeconds(props.readTimeoutSeconds()));
        this.rest = RestClient.builder().requestFactory(factory).baseUrl(props.baseUrl()).build();
    }

    public VoiceAudio synthesize(String text, String language) {
        byte[] audio = post(text, "/v1/text-to-speech/{voiceId}", MediaType.valueOf("audio/mpeg"), byte[].class);
        if (audio == null || audio.length == 0) {
            throw new ElevenLabsException("ElevenLabs returned no audio. Try generating the voice again.", false, null);
        }
        return voice(Base64.getEncoder().encodeToString(audio), language);
    }

    /** Same voice, plus the time at which each sentence is spoken. */
    public TimedVoice synthesizeTimed(String text, String language) {
        JsonNode reply = post(text, "/v1/text-to-speech/{voiceId}/with-timestamps", MediaType.APPLICATION_JSON, JsonNode.class);
        String audio = reply == null ? "" : reply.path("audio_base64").asText("");
        List<VoiceCue> cues = reply == null ? List.of() : sentenceCues(reply.path("alignment"));
        if (audio.isBlank() || cues.isEmpty()) {
            throw new ElevenLabsException("ElevenLabs returned no audio or no timing. Try generating the voice again.", false, null);
        }
        return new TimedVoice(voice(audio, language), cues);
    }

    /** Groups ElevenLabs' per-character times into sentences. */
    static List<VoiceCue> sentenceCues(JsonNode alignment) {
        JsonNode chars = alignment.path("characters");
        JsonNode starts = alignment.path("character_start_times_seconds");
        JsonNode ends = alignment.path("character_end_times_seconds");
        List<VoiceCue> cues = new ArrayList<>();
        StringBuilder sentence = new StringBuilder();
        double start = 0;
        for (int i = 0; i < chars.size(); i++) {
            String c = chars.get(i).asText();
            if (sentence.isEmpty()) {
                if (c.isBlank()) {
                    continue;
                }
                start = starts.path(i).asDouble();
            }
            sentence.append(c);
            boolean last = i == chars.size() - 1;
            if (last || (".?!".contains(c) && chars.get(i + 1).asText().isBlank())) {
                cues.add(new VoiceCue(sentence.toString().trim(), start, ends.path(i).asDouble()));
                sentence.setLength(0);
            }
        }
        return cues;
    }

    private VoiceAudio voice(String base64, String language) {
        return new VoiceAudio(base64, "audio/mpeg", props.voiceId(), props.model(), language);
    }

    private <T> T post(String text, String path, MediaType accept, Class<T> type) {
        if (!props.hasApiKey()) {
            throw new ElevenLabsException(
                    "ELEVENLABS_API_KEY is not set. Put it in backend/.env or the environment and restart.",
                    true, null);
        }
        if (!props.hasVoiceId()) {
            throw new ElevenLabsException(
                    "ELEVENLABS_VOICE_ID is not set. Copy a voice ID from ElevenLabs and restart.", true, null);
        }
        if (text == null || text.isBlank() || text.length() > 10_000) {
            throw new BusinessRuleException("ElevenLabs voice text must be between 1 and 10,000 characters.");
        }

        ObjectNode body = mapper.createObjectNode();
        body.put("text", text);
        body.put("model_id", props.model());

        try {
            T reply = rest.post()
                    .uri(uriBuilder -> uriBuilder.path(path)
                            .queryParam("output_format", props.outputFormat())
                            .build(props.voiceId()))
                    .header("xi-api-key", props.apiKey())
                    .accept(accept)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(type);
            meter.voice(text.length());
            return reply;
        } catch (RestClientResponseException e) {
            throw new ElevenLabsException(providerError(e), false, e);
        } catch (ResourceAccessException e) {
            throw new ElevenLabsException("Could not reach ElevenLabs: " + e.getMessage(), false, e);
        }
    }

    private String providerError(RestClientResponseException e) {
        int status = e.getStatusCode().value();
        String detail = "";
        try {
            JsonNode body = mapper.readTree(e.getResponseBodyAsString());
            JsonNode detailNode = body.path("detail");
            detail = detailNode.isObject()
                    ? detailNode.path("message").asText("")
                    : detailNode.asText("");
            if (detail.isBlank()) {
                detail = body.path("message").asText("");
            }
        } catch (Exception ignored) {
            // Keep a safe status-based message when the provider body is not JSON.
        }
        if (status == 401) {
            return "ElevenLabs rejected the API key (HTTP 401). Check that the key is active and copied completely.";
        }
        if (status == 402) {
            return "ElevenLabs requires an active plan or available credits (HTTP 402)."
                    + (detail.isBlank() ? " Check Billing/Usage in ElevenLabs." : " " + detail);
        }
        if (status == 404) {
            return "ElevenLabs could not find this voice ID (HTTP 404). Copy the ID from My Voices again.";
        }
        if (status == 422) {
            return "ElevenLabs rejected the voice request (HTTP 422)."
                    + (detail.isBlank() ? " Check the voice ID, model and output format." : " " + detail);
        }
        return "ElevenLabs returned HTTP " + status + "."
                + (detail.isBlank() ? " Check the API key, voice ID and account." : " " + detail);
    }

    public record TimedVoice(VoiceAudio audio, List<VoiceCue> cues) {
    }

    public record VoiceAudio(String base64, String mimeType, String voiceId, String model, String language) {
    }
}
