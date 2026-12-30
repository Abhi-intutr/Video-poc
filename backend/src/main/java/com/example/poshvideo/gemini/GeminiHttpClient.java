package com.example.poshvideo.gemini;

import com.example.poshvideo.config.GeminiProperties;
import com.example.poshvideo.service.UsageMeter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/** Calls the Gemini generateContent REST endpoint. The API key stays on the server. */
@Component
public class GeminiHttpClient implements GeminiClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiHttpClient.class);

    private final GeminiProperties props;
    private final ObjectMapper mapper;
    private final RestClient rest;
    private final UsageMeter meter;

    public GeminiHttpClient(GeminiProperties props, ObjectMapper mapper, UsageMeter meter) {
        this.meter = meter;
        this.props = props;
        this.mapper = mapper;
        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build());
        factory.setReadTimeout(Duration.ofSeconds(props.readTimeoutSeconds()));
        this.rest = RestClient.builder().requestFactory(factory).baseUrl(props.baseUrl()).build();
    }

    @Override
    public GeminiResponse generate(GeminiRequest request) {
        if (!props.hasApiKey()) {
            throw new GeminiException(
                    "GEMINI_API_KEY is not set. Put it in backend/.env or the environment and restart.", true, null);
        }
        ObjectNode body = buildBody(request);
        long backoff = props.initialBackoffMs();
        GeminiException last = null;

        for (int attempt = 1; attempt <= props.maxAttempts(); attempt++) {
            try {
                log.info("Gemini call purpose={} model={} attempt={}", request.purpose(), request.model(), attempt);
                JsonNode response = rest.post()
                        .uri("/models/{model}:generateContent", request.model())
                        .header("x-goog-api-key", props.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body)
                        .retrieve()
                        .body(JsonNode.class);
                return parse(response);
            } catch (HttpStatusCodeException e) {
                int code = e.getStatusCode().value();
                String detail = truncate(e.getResponseBodyAsString(), 600);
                last = new GeminiException("Gemini returned HTTP " + code + ": " + detail, false, e);
                // Only timeouts, rate limits and server errors are worth retrying.
                if (code != 429 && code < 500) {
                    throw last;
                }
            } catch (ResourceAccessException e) {
                last = new GeminiException("Could not reach Gemini: " + e.getMessage(), false, e);
            }
            if (attempt < props.maxAttempts()) {
                log.warn("Gemini call failed ({}); retrying in {} ms", last.getMessage(), backoff);
                sleep(backoff);
                backoff *= 2;
            }
        }
        throw last;
    }

    private ObjectNode buildBody(GeminiRequest r) {
        ObjectNode root = mapper.createObjectNode();
        root.putObject("systemInstruction").putArray("parts").addObject().put("text", r.system());
        ObjectNode content = root.putArray("contents").addObject();
        content.put("role", "user");
        content.putArray("parts").addObject().put("text", r.user());

        ObjectNode gen = root.putObject("generationConfig");
        if (r.json()) {
            gen.put("responseMimeType", "application/json");
        }
        if (props.temperature() != null) {
            gen.put("temperature", props.temperature());
        }
        if (props.thinkingLevel() != null && !props.thinkingLevel().isBlank()) {
            gen.putObject("thinkingConfig").put("thinkingLevel", props.thinkingLevel());
        }
        if (r.useSearch()) {
            root.putArray("tools").addObject().putObject("google_search");
        }
        return root;
    }

    private GeminiResponse parse(JsonNode response) {
        if (response == null) {
            throw new GeminiException("Gemini returned an empty response.");
        }
        meter.text(response);
        JsonNode candidate = response.path("candidates").path(0);
        if (candidate.isMissingNode()) {
            String reason = response.path("promptFeedback").path("blockReason").asText("no candidates returned");
            throw new GeminiException("Gemini returned no answer (" + reason + ").");
        }
        StringBuilder text = new StringBuilder();
        for (JsonNode part : candidate.path("content").path("parts")) {
            if (!part.path("thought").asBoolean(false) && part.hasNonNull("text")) {
                text.append(part.get("text").asText());
            }
        }
        if (text.isEmpty()) {
            throw new GeminiException(
                    "Gemini returned no text (finishReason=" + candidate.path("finishReason").asText("unknown") + ").");
        }
        // De-duplicate sources by URI, keep order.
        Map<String, GroundingSource> sources = new LinkedHashMap<>();
        JsonNode chunks = candidate.path("groundingMetadata").path("groundingChunks");
        if (chunks instanceof ArrayNode) {
            for (JsonNode chunk : chunks) {
                JsonNode web = chunk.path("web");
                String uri = web.path("uri").asText("");
                if (!uri.isBlank()) {
                    sources.putIfAbsent(uri, new GroundingSource(web.path("title").asText(uri), uri));
                }
            }
        }
        return new GeminiResponse(text.toString(), new ArrayList<>(sources.values()));
    }

    private static String truncate(String s, int max) {
        return s == null ? "" : (s.length() <= max ? s : s.substring(0, max) + "...");
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GeminiException("Interrupted while waiting to retry.");
        }
    }

    /** Used by services to read JSON that a model returned, tolerating code fences and stray prose. */
    public static String extractJson(String raw) {
        String s = raw.trim();
        if (s.startsWith("```")) {
            int firstNewline = s.indexOf('\n');
            int lastFence = s.lastIndexOf("```");
            if (firstNewline > 0 && lastFence > firstNewline) {
                s = s.substring(firstNewline + 1, lastFence).trim();
            }
        }
        int start = s.indexOf('{');
        int end = s.lastIndexOf('}');
        return (start >= 0 && end > start) ? s.substring(start, end + 1) : s;
    }
}
