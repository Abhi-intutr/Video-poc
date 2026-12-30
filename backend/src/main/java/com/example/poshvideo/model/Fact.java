package com.example.poshvideo.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * One entry of the fact sheet. status is draft, approved or rejected. inForce says whether it is current law:
 * yes, no (history or a proposal) or unverified. It and conditions are null when the sheet doesn't say.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Fact(
        @Size(max = 20) String id,
        @NotBlank @Size(max = 1000) String fact,
        @Valid Source source,
        @NotBlank @Pattern(regexp = "draft|approved|rejected") String status,
        @Size(max = 20) List<@NotBlank @Size(max = 500) String> conditions,
        @Pattern(regexp = "yes|no|unverified") String inForce) {

    @JsonIgnore
    public boolean isApproved() {
        return "approved".equals(status);
    }

    public Fact withId(String newId) {
        return new Fact(newId, fact, source, status, conditions, inForce);
    }

    public Fact withStatus(String newStatus) {
        return new Fact(id, fact, source, newStatus, conditions, inForce);
    }

    /** Everything a script may take numbers and wording from. */
    public String fullText() {
        return conditions == null || conditions.isEmpty() ? fact : fact + " " + String.join(" ", conditions);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Source(@Size(max = 300) String title, @Size(max = 100) String section, @Size(max = 1000) String url) {
    }
}
