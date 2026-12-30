package com.example.poshvideo.service;

import com.example.poshvideo.config.PricingProperties;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

/** Collects what the paid API calls on the current thread used, so the audit list can show it per step. */
@Component
public class UsageMeter {

    public record Usage(long inputTokens, long outputTokens, long characters, double costUsd) {
        boolean isNone() {
            return equals(NONE);
        }

        Usage plus(long in, long out, long chars, double cost) {
            return new Usage(inputTokens + in, outputTokens + out, characters + chars, costUsd + cost);
        }
    }

    private static final Usage NONE = new Usage(0, 0, 0, 0);

    private final PricingProperties prices;
    private final ThreadLocal<Usage> current = ThreadLocal.withInitial(() -> NONE);

    public UsageMeter(PricingProperties prices) {
        this.prices = prices;
    }

    /** Returns what was used since the last call and starts again from zero. */
    public Usage take() {
        Usage used = current.get();
        current.remove();
        return used;
    }

    public void text(JsonNode response) {
        JsonNode usage = response.path("usageMetadata");
        // Web search results are fed back to the model as extra input.
        long in = usage.path("promptTokenCount").asLong() + usage.path("toolUsePromptTokenCount").asLong();
        long out = outputTokens(usage);
        add(in, out, 0, in * prices.textInputPerMillion() / 1e6 + out * prices.textOutputPerMillion() / 1e6);
    }

    public void image(JsonNode response) {
        JsonNode usage = response.path("usageMetadata");
        add(usage.path("promptTokenCount").asLong(), outputTokens(usage), 0, prices.perImage());
    }

    /** Falls back to the published tokens-per-second rate when the reply carries no usage. */
    public void video(JsonNode interaction, long seconds) {
        long in = interaction.path("usage").path("total_input_tokens").asLong();
        long out = interaction.path("usage").path("total_output_tokens").asLong();
        if (out == 0) {
            out = seconds * prices.videoTokensPerSecond();
        }
        add(in, out, 0, in * prices.videoInputPerMillion() / 1e6 + out * prices.videoOutputPerMillion() / 1e6);
    }

    public void voice(int characters) {
        add(0, 0, characters, characters * prices.voicePerThousandCharacters() / 1000);
    }

    private static long outputTokens(JsonNode usage) {
        return usage.path("candidatesTokenCount").asLong() + usage.path("thoughtsTokenCount").asLong();
    }

    private void add(long in, long out, long chars, double cost) {
        current.set(current.get().plus(in, out, chars, cost));
    }
}
