package com.fitness.aiservice.exception;

/**
 * Non-retryable exception representing invalid AI configuration, rejected 4xx requests, or malformed JSON output.
 */
public class PermanentAiException extends RuntimeException {
    public PermanentAiException(String message) {
        super(message);
    }

    public PermanentAiException(String message, Throwable cause) {
        super(message, cause);
    }
}
