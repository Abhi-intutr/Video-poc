package com.example.poshvideo.service;

/** A safe, user-facing error from the ElevenLabs TTS provider. */
public class ElevenLabsException extends RuntimeException {

    private final boolean notConfigured;

    public ElevenLabsException(String message, boolean notConfigured, Throwable cause) {
        super(message, cause);
        this.notConfigured = notConfigured;
    }

    public boolean isNotConfigured() {
        return notConfigured;
    }
}
