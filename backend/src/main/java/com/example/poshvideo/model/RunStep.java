package com.example.poshvideo.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;

/** One row of the audit list for a one-button video run. Usage and cost add up across retries. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RunStep(Key key, State status, Instant startedAt, Instant finishedAt, String detail, String error,
                      long inputTokens, long outputTokens, long characters, double costUsd) {

    public enum Key { FACTS, SCRIPT, CHECK, ILLUSTRATIONS, VOICE, VIDEO }

    public enum State { WAITING, RUNNING, DONE, FAILED }

    public static RunStep waiting(Key key) {
        return new RunStep(key, State.WAITING, null, null, null, null, 0, 0, 0, 0);
    }

    public RunStep reset() {
        return new RunStep(key, State.WAITING, null, null, null, null, inputTokens, outputTokens, characters, costUsd);
    }

    public RunStep running() {
        return new RunStep(key, State.RUNNING, Instant.now(), null, null, null,
                inputTokens, outputTokens, characters, costUsd);
    }

    public RunStep withDetail(String text) {
        return new RunStep(key, status, startedAt, finishedAt, text, error, inputTokens, outputTokens, characters, costUsd);
    }

    public RunStep done(String text) {
        return new RunStep(key, State.DONE, startedAt, Instant.now(), text, null,
                inputTokens, outputTokens, characters, costUsd);
    }

    public RunStep failed(String message) {
        return new RunStep(key, State.FAILED, startedAt, Instant.now(), detail, message,
                inputTokens, outputTokens, characters, costUsd);
    }

    public RunStep plusUsage(long in, long out, long chars, double cost) {
        return new RunStep(key, status, startedAt, finishedAt, detail, error,
                inputTokens + in, outputTokens + out, characters + chars, costUsd + cost);
    }
}
