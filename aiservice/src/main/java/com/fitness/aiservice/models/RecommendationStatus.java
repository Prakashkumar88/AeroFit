package com.fitness.aiservice.models;

/**
 * Processing lifecycle status of an asynchronous AI workout recommendation.
 */
public enum RecommendationStatus {
    PENDING,
    PROCESSING,
    COMPLETED,
    FAILED
}
