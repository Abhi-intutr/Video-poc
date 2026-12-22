package com.example.poshvideo.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "gemini.omni")
public record GeminiOmniProperties(
        String model,
        String duration,
        String resolution,
        String aspectRatio,
        int readTimeoutSeconds) {
}
