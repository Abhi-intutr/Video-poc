package com.example.poshvideo.service;

/** A request that is valid on its own but not allowed in the job's current state. Maps to HTTP 409. */
public class BusinessRuleException extends RuntimeException {
    public BusinessRuleException(String message) {
        super(message);
    }
}
