package com.fitness.aiservice.models;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.util.List;

@Document(collection = "recommendations")
@CompoundIndex(name = "idx_recommendations_user_created", def = "{'userId': 1, 'createdAt': -1}")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Recommendation {
    @Id
    private String id;

    @Indexed(unique = true)
    private String activityId;

    private String type;

    @Indexed
    private String userId;

    private RecommendationStatus status;
    private String errorReason;
    private String lastEventId;
    private Integer attemptCount;

    private String summary;
    private List<String> observations;
    private String recommendation;
    private List<String> improvements;
    private List<String> suggestions;
    private List<String> recoverySuggestions;
    private List<String> safety;
    private String safetyDisclaimer;

    @CreatedDate
    private LocalDateTime createdAt;

    @LastModifiedDate
    private LocalDateTime updatedAt;
}
