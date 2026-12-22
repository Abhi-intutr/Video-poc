package com.example.poshvideo.model;

import com.fasterxml.jackson.annotation.JsonValue;

/** States reached by the fact, script, review and production pipeline. */
public enum JobStatus {
    DRAFT("draft"),
    FACTS_REVIEW("facts_review"),
    NEEDS_FACTS("needs_facts"),
    SCRIPT_REVIEW("script_review"),
    PRODUCING("producing"),
    PUBLISHED("published"),
    FAILED("failed");

    private final String value;

    JobStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }
}
