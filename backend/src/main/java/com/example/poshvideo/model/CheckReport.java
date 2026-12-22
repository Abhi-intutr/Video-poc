package com.example.poshvideo.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.util.List;

/**
 * Result of step 4: code checks first, then Prompt 2.
 * prompt2 is null when the code checks failed (Prompt 2 is skipped to save a call).
 */
public record CheckReport(
        List<CheckResult> codeChecks,
        boolean codePassed,
        Prompt2Result prompt2,
        Boolean prompt2Passed,
        boolean passed,
        Instant checkedAt) {

    public record CheckResult(String name, boolean passed, List<String> details) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Prompt2Result(
            String verdict,
            List<LineResult> lines,
            Boolean objectiveTaught,
            List<FairnessIssue> fairnessIssues) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LineResult(
            Integer scene, String location, String text, String result, String reason, String suggestedFix) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FairnessIssue(Integer scene, String location, String issue, String suggestedFix) {
    }
}
