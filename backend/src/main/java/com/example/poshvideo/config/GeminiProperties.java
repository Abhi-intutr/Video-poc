package com.example.poshvideo.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "gemini")
public record GeminiProperties(
        String apiKey,
        String baseUrl,
        String factModel,
        String scriptModel,
        String checkModel,
        String imageModel,
        Double temperature,
        String thinkingLevel,
        int maxAttempts,
        long initialBackoffMs,
        int readTimeoutSeconds) {

    public boolean hasApiKey() {
        return apiKey != null && !apiKey.isBlank();
    }
}
