package com.example.poshvideo.service;

import com.example.poshvideo.config.GeminiProperties;
import com.example.poshvideo.gemini.GeminiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/** Generates scene artwork using the existing Gemini API key and an image-capable Gemini model. */
@Service
public class GeminiImageService {

    private final GeminiProperties props;
    private final ObjectMapper mapper;
    private final RestClient rest;
    private final UsageMeter meter;

    public GeminiImageService(GeminiProperties props, ObjectMapper mapper, UsageMeter meter) {
        this.meter = meter;
        this.props = props;
        this.mapper = mapper;
        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build());
        factory.setReadTimeout(Duration.ofSeconds(props.readTimeoutSeconds()));
        this.rest = RestClient.builder().requestFactory(factory).baseUrl(props.baseUrl()).build();
    }

    public GeneratedImage generate(String prompt) {
        if (!props.hasApiKey()) {
            throw new GeminiException(
                    "GEMINI_API_KEY is not set. Put it in backend/.env or the environment and restart.", true, null);
        }
        ObjectNode body = mapper.createObjectNode();
        body.putObject("systemInstruction").putArray("parts").addObject().put("text",
                "Create one polished educational illustration. Use a clean 2D vector-animation style, diverse Indian workplace characters where people are needed, no captions, no logos, no watermark, and no readable text inside the image.");
        body.putArray("contents").addObject().put("role", "user")
                .putArray("parts").addObject().put("text", prompt);
        ObjectNode generation = body.putObject("generationConfig");
        generation.putArray("responseModalities").add("TEXT").add("IMAGE");
        generation.putObject("imageConfig").put("aspectRatio", "16:9");

        try {
            JsonNode response = rest.post()
                    .uri("/models/{model}:generateContent", props.imageModel())
                    .header("x-goog-api-key", props.apiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
            for (JsonNode part : response == null ? mapper.createArrayNode() : response.path("candidates").path(0).path("content").path("parts")) {
                JsonNode inline = part.has("inlineData") ? part.path("inlineData") : part.path("inline_data");
                String data = inline.path("data").asText("");
                if (!data.isBlank()) {
                    meter.image(response);
                    return new GeneratedImage(data, inline.path("mimeType").asText("image/png"));
                }
            }
            throw new GeminiException("Gemini returned no image for this scene.");
        } catch (HttpStatusCodeException e) {
            throw new GeminiException("Gemini image generation returned HTTP " + e.getStatusCode().value() + ".",
                    false, e);
        } catch (ResourceAccessException e) {
            throw new GeminiException("Could not reach Gemini image generation: " + e.getMessage(), false, e);
        }
    }

    public record GeneratedImage(String base64, String mimeType) {
    }
}
