package com.example.poshvideo.gemini;

public class GeminiException extends RuntimeException {

    private final boolean notConfigured;

    public GeminiException(String message) {
        this(message, false, null);
    }

    public GeminiException(String message, boolean notConfigured, Throwable cause) {
        super(message, cause);
        this.notConfigured = notConfigured;
    }

    public boolean isNotConfigured() {
        return notConfigured;
    }
}
