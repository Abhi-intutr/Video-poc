package com.example.poshvideo.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "pipeline")
public record PipelineProperties(String dataDir, String languageStyle, int maxScriptRetries) {
}
