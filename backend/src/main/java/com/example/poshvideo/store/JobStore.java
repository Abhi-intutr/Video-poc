package com.example.poshvideo.store;

import com.example.poshvideo.config.PipelineProperties;
import com.example.poshvideo.model.Job;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;

/** Keeps jobs in memory and mirrors each one to data/jobs/{id}.json so a restart loses nothing. */
@Repository
public class JobStore {

    private static final Logger log = LoggerFactory.getLogger(JobStore.class);

    private final ObjectMapper mapper;
    private final Path dir;
    private final Map<String, Job> jobs = new ConcurrentHashMap<>();

    public JobStore(ObjectMapper mapper, PipelineProperties props) {
        this.mapper = mapper;
        this.dir = Path.of(props.dataDir(), "jobs");
    }

    @PostConstruct
    void load() throws IOException {
        Files.createDirectories(dir);
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                try {
                    Job job = mapper.readValue(p.toFile(), Job.class);
                    jobs.put(job.id, job);
                } catch (IOException e) {
                    log.warn("Skipping unreadable job file {}: {}", p, e.getMessage());
                }
            }
        }
        log.info("Loaded {} job(s) from {}", jobs.size(), dir.toAbsolutePath());
    }

    public Optional<Job> find(String id) {
        return Optional.ofNullable(jobs.get(id));
    }

    public List<Job> all() {
        return jobs.values().stream().sorted(Comparator.comparing((Job j) -> j.createdAt).reversed()).toList();
    }

    public synchronized Job save(Job job) {
        jobs.put(job.id, job);
        try {
            Path target = dir.resolve(job.id + ".json");
            Path tmp = dir.resolve(job.id + ".json.tmp");
            mapper.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), job);
            Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not save job " + job.id, e);
        }
        return job;
    }
}
