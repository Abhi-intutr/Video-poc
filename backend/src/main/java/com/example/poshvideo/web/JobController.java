package com.example.poshvideo.web;

import com.example.poshvideo.model.Fact;
import com.example.poshvideo.model.Job;
import com.example.poshvideo.service.JobService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/jobs")
public class JobController {

    public record CreateJobRequest(
            @NotBlank @Size(max = 2000) String topicDescription,
            @NotBlank @Size(max = 500) String learningObjective,
            @NotBlank @Size(max = 100) String role) {
    }

    /** sourceDocuments empty = the model searches the web. */
    public record BuildFactsRequest(@Size(max = 60000) String sourceDocuments) {
    }

    public record WriteScriptRequest(Boolean useCheckFeedback) {
    }

    public record VoiceRequest(@NotBlank String language) {
    }

    private final JobService jobs;

    public JobController(JobService jobs) {
        this.jobs = jobs;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Job create(@Valid @RequestBody CreateJobRequest req) {
        return jobs.create(req.topicDescription(), req.learningObjective(), req.role());
    }

    @GetMapping
    public List<Job> list() {
        return jobs.list();
    }

    @GetMapping("/{id}")
    public Job get(@PathVariable String id) {
        return jobs.get(id);
    }

    @PostMapping("/{id}/facts/build")
    public Job buildFacts(@PathVariable String id, @Valid @RequestBody(required = false) BuildFactsRequest req) {
        return jobs.buildFacts(id, req == null ? null : req.sourceDocuments());
    }

    @PostMapping("/{id}/facts/sample")
    public Job loadSample(@PathVariable String id) {
        return jobs.loadSampleFacts(id);
    }

    @PutMapping("/{id}/facts")
    public Job saveFacts(@PathVariable String id, @RequestBody List<@Valid Fact> facts) {
        return jobs.saveFacts(id, facts);
    }

    @PostMapping("/{id}/script")
    public Job writeScript(@PathVariable String id, @RequestBody(required = false) WriteScriptRequest req) {
        return jobs.writeScript(id, req != null && Boolean.TRUE.equals(req.useCheckFeedback()));
    }

    @PostMapping("/{id}/check")
    public Job check(@PathVariable String id) {
        return jobs.checkScript(id);
    }

    @PostMapping("/{id}/script/approve")
    public Job approve(@PathVariable String id) {
        return jobs.approveScript(id);
    }

    @PostMapping("/{id}/production/prepare")
    public Job prepareProduction(@PathVariable String id) {
        return jobs.prepareProduction(id);
    }

    @PostMapping("/{id}/production/hindi")
    public Job generateHindi(@PathVariable String id) {
        return jobs.generateHindi(id);
    }

    @PostMapping("/{id}/production/images")
    public Job generateImages(@PathVariable String id) {
        return jobs.generateImages(id);
    }

    @PostMapping("/{id}/production/illustrated-video")
    public Job generateIllustratedVideo(@PathVariable String id) {
        return jobs.generateIllustratedVideo(id);
    }

    @PostMapping("/{id}/production/omni-video")
    public Job generateOmniVideo(@PathVariable String id) {
        return jobs.generateOmniVideo(id);
    }

    @PostMapping("/{id}/production/omni-voice")
    public Job generateOmniVoice(@PathVariable String id) {
        return jobs.generateOmniVoice(id);
    }

    @PostMapping("/{id}/production/publish")
    public Job publishProduction(@PathVariable String id) {
        return jobs.publishProduction(id);
    }

    @PostMapping("/{id}/production/voice")
    public Job generateVoice(@PathVariable String id, @Valid @RequestBody VoiceRequest req) {
        return jobs.generateVoice(id, req.language());
    }

    @GetMapping("/{id}/production/package")
    public Job productionPackage(@PathVariable String id) {
        return jobs.get(id);
    }
}
