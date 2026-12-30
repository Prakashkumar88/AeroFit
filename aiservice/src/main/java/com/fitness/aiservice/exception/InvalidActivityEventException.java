package com.fitness.aiservice.exception;

/**
 * Non-retryable exception thrown when an inbound Kafka activity event fails contract validation.
 */
public class InvalidActivityEventException extends RuntimeException {
    public InvalidActivityEventException(String message) {
        super(message);
    }
}
