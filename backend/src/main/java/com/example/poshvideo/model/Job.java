package com.example.poshvideo.model;

import com.example.poshvideo.gemini.GeminiClient.GroundingSource;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * One video job. A plain mutable holder is fine for a single-user PoC; the real pipeline
 * would store this as JSONB in Postgres (see the design's video record).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Job {

    public String id;
    public JobStatus status = JobStatus.DRAFT;
    public String topicDescription;
    public String learningObjective;
    public String role;

    public List<Fact> factSheet = new ArrayList<>();
    public FactNotes factNotes;
    public List<GroundingSource> groundingSources = new ArrayList<>();

    public Script script;
    /** How many times Prompt 1 ran for the current script (1 = first try). */
    public int scriptAttempts;
    public CheckReport checkReport;
    public Production production;

    /** Steps of a one-button run, in order. Empty for jobs made step by step. */
    public volatile List<RunStep> runSteps = List.of();

    public String error;
    public List<String> log = new ArrayList<>();
    public Instant createdAt = Instant.now();
    public Instant updatedAt = Instant.now();
    public Instant approvedAt;

    /** Things the fact-building step wants a reviewer to see. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FactNotes(List<String> conflicts, List<String> gaps, List<String> notesForReviewer) {
    }

    public void log(String message) {
        log.add(Instant.now() + "  " + message);
        updatedAt = Instant.now();
    }
}
