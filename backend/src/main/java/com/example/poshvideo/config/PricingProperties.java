package com.example.poshvideo.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Published provider prices in USD, used only for the estimated costs in the audit list. */
@ConfigurationProperties(prefix = "pricing")
public record PricingProperties(
        double textInputPerMillion,
        double textOutputPerMillion,
        double perImage,
        double videoInputPerMillion,
        double videoOutputPerMillion,
        long videoTokensPerSecond,
        double voicePerThousandCharacters) {
}
