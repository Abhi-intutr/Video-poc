package com.example.poshvideo.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/** Script JSON from Prompt 1 (Appendix A). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Script(
        String status,
        String title,
        List<Scene> scenes,
        Integer wordCount,
        List<String> factsUsed,
        List<String> factsNotUsed,
        List<String> missingFacts,
        List<String> conflicts,
        List<String> notesForReviewer) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Scene(
            Integer scene,
            List<Line> lines,
            OnScreenText onScreenText,
            String imagePrompt,
            String camera,
            String motion) {
    }

    /** type is fact, example or link. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Line(String text, String type, List<String> factIds) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OnScreenText(String text, List<String> factIds) {
    }

    @JsonIgnore
    public boolean isOk() {
        return "ok".equals(status);
    }

    @JsonIgnore
    public boolean isInsufficientFacts() {
        return "insufficient_facts".equals(status);
    }
}
