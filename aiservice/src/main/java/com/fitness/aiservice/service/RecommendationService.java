package com.fitness.aiservice.service;

import com.fitness.aiservice.models.Recommendation;
import com.fitness.aiservice.repository.RecommendationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@RequiredArgsConstructor
public class RecommendationService {
    private final RecommendationRepository recommendationRepository;

    public List<Recommendation> getUserRecommendation(String userId, String authenticatedUserId) {
        if (!StringUtils.hasText(authenticatedUserId)) {
            throw new AccessDeniedException("Authenticated user identity is required");
        }
        if (!StringUtils.hasText(userId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "User identifier is required");
        }
        String canonicalUserId = authenticatedUserId.trim();
        if (!canonicalUserId.equals(userId.trim())) {
            throw new AccessDeniedException("Not authorized to access recommendations for another user");
        }
        return recommendationRepository.findByUserIdOrderByCreatedAtDesc(canonicalUserId);
    }

    public Recommendation getActivityRecommendation(String activityId, String authenticatedUserId) {
        if (!StringUtils.hasText(authenticatedUserId)) {
            throw new AccessDeniedException("Authenticated user identity is required");
        }
        if (!StringUtils.hasText(activityId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Activity identifier is required");
        }
        String lookupId = activityId.trim();
        Recommendation recommendation = recommendationRepository.findByActivityId(lookupId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "No recommendation found for this activity: " + lookupId));

        if (!authenticatedUserId.trim().equals(recommendation.getUserId())) {
            throw new AccessDeniedException("Not authorized to access this recommendation");
        }
        return recommendation;
    }
}
