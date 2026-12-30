package com.example.poshvideo.web;

import com.example.poshvideo.model.Fact;
import com.example.poshvideo.model.Job;
import com.example.poshvideo.model.Production;
import com.example.poshvideo.model.RunStep;
import com.example.poshvideo.service.BusinessRuleException;
import com.example.poshvideo.service.JobService;
import com.example.poshvideo.service.VideoRunService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The one-button flow. Replies leave out the media so the page can poll them cheaply. */
@RestController
@RequestMapping("/api/videos")
public class VideoController {

    public record CreateVideoRequest(
            @NotBlank @Size(max = 2000) String topicDescription,
            @NotBlank @Size(max = 500) String learningObjective,
            @NotBlank @Size(max = 100) String role,
            @NotEmpty List<@NotNull @Valid Fact> facts) {
    }

    public record VideoView(String id, String learningObjective, String topicDescription, String role, Instant createdAt,
                            List<RunStep> steps, boolean videoReady, Instant videoGeneratedAt, String script,
                            List<String> log) {
        static VideoView of(Job job) {
            Production p = job.production;
            boolean ready = p != null && p.illustratedVideoBase64 != null;
            return new VideoView(job.id, job.learningObjective, job.topicDescription, job.role, job.createdAt,
                    job.runSteps, ready, ready ? p.illustratedVideoGeneratedAt : null,
                    p == null ? null : p.englishNarration, new ArrayList<>(job.log));
        }
    }

    private final VideoRunService runs;
    private final JobService jobs;

    public VideoController(VideoRunService runs, JobService jobs) {
        this.runs = runs;
        this.jobs = jobs;
    }

    /** Creates a job from the form and its fact sheet, and starts its video in the background. */
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public VideoView create(@Valid @RequestBody CreateVideoRequest req) {
        return VideoView.of(runs.start(req.topicDescription(), req.learningObjective(), req.role(), req.facts()));
    }

    /** Starts, retries or remakes the video of an existing job in the background and returns at once. */
    @PostMapping("/{id}/generate")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public VideoView generate(@PathVariable String id) {
        return VideoView.of(runs.start(id));
    }

    /** One-button runs, plus finished videos made step by step. */
    @GetMapping
    public List<VideoView> list() {
        return jobs.list().stream().map(VideoView::of).filter(v -> v.videoReady() || !v.steps().isEmpty()).toList();
    }

    @GetMapping("/{id}")
    public VideoView get(@PathVariable String id) {
        return VideoView.of(jobs.get(id));
    }

    @GetMapping("/{id}/file")
    public ResponseEntity<Resource> file(@PathVariable String id) {
        Production p = jobs.get(id).production;
        String video = p == null ? null : p.illustratedVideoBase64;
        if (video == null) {
            throw new BusinessRuleException("This video is not ready yet.");
        }
        return ResponseEntity.ok().contentType(MediaType.valueOf("video/mp4"))
                .body(new ByteArrayResource(Base64.getDecoder().decode(video)));
    }
}
