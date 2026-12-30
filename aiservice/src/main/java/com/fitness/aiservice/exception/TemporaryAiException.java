package com.fitness.aiservice.exception;

/**
 * Retryable exception representing transient Gemini rate limits, 5xx errors, or network timeouts.
 */
public class TemporaryAiException extends RuntimeException {
    public TemporaryAiException(String message) {
        super(message);
    }

    public TemporaryAiException(String message, Throwable cause) {
        super(message, cause);
    }
}
