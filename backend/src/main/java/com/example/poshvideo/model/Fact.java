package com.example.poshvideo.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** One entry of the fact sheet. status is draft, approved or rejected. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Fact(
        @Size(max = 20) String id,
        @NotBlank @Size(max = 1000) String fact,
        @Valid Source source,
        @NotBlank @Pattern(regexp = "draft|approved|rejected") String status) {

    @JsonIgnore
    public boolean isApproved() {
        return "approved".equals(status);
    }

    public Fact withId(String newId) {
        return new Fact(newId, fact, source, status);
    }

    public Fact withStatus(String newStatus) {
        return new Fact(id, fact, source, newStatus);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Source(@Size(max = 300) String title, @Size(max = 100) String section, @Size(max = 1000) String url) {
    }
}
