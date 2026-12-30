package com.fitness.aiservice;

import com.fitness.aiservice.models.Recommendation;
import com.fitness.aiservice.repository.RecommendationRepository;
import com.fitness.aiservice.service.RecommendationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RecommendationServiceTests {

    @Mock
    private RecommendationRepository recommendationRepository;

    @InjectMocks
    private RecommendationService recommendationService;

    @Test
    void getUserRecommendationEnforcesCallerIdentity() {
        Recommendation rec = Recommendation.builder().id("r1").userId("user-a").build();
        when(recommendationRepository.findByUserIdOrderByCreatedAtDesc("user-a")).thenReturn(List.of(rec));

        assertThrows(AccessDeniedException.class,
                () -> recommendationService.getUserRecommendation("user-b", "user-a"));
        assertEquals(1, recommendationService.getUserRecommendation("user-a", "user-a").size());
    }

    @Test
    void getActivityRecommendationEnforcesOwnershipAndNotFound() {
        Recommendation ownedByB = Recommendation.builder().id("r2").activityId("act-b").userId("user-b").build();
        when(recommendationRepository.findByActivityId("act-b")).thenReturn(Optional.of(ownedByB));

        assertThrows(AccessDeniedException.class,
                () -> recommendationService.getActivityRecommendation("act-b", "user-a"));
        assertEquals("r2", recommendationService.getActivityRecommendation("act-b", "user-b").getId());

        when(recommendationRepository.findByActivityId("missing")).thenReturn(Optional.empty());
        ResponseStatusException notFound = assertThrows(ResponseStatusException.class,
                () -> recommendationService.getActivityRecommendation("missing", "user-a"));
        assertEquals(HttpStatus.NOT_FOUND, notFound.getStatusCode());
    }
}
