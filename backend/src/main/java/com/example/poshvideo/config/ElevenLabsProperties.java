package com.example.poshvideo.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "elevenlabs")
public record ElevenLabsProperties(
        String apiKey,
        String baseUrl,
        String voiceId,
        String model,
        String outputFormat,
        int readTimeoutSeconds) {

    public boolean hasApiKey() {
        return apiKey != null && !apiKey.isBlank();
    }

    public boolean hasVoiceId() {
        return voiceId != null && !voiceId.isBlank();
    }
}
