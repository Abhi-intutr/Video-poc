package com.example.poshvideo.service;

public class JobNotFoundException extends RuntimeException {
    public JobNotFoundException(String id) {
        super("No job with id " + id);
    }
}
