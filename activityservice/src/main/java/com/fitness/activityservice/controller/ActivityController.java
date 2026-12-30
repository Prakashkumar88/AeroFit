package com.fitness.activityservice.controller;

import com.fitness.activityservice.dto.ActivityRequest;
import com.fitness.activityservice.dto.ActivityResponse;
import com.fitness.activityservice.service.ActivityService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/activities")
@RequiredArgsConstructor
public class ActivityController {

    private final ActivityService activityService;

    @PostMapping
    public ResponseEntity<ActivityResponse> trackActivity(
            @Valid @RequestBody ActivityRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        String subject = requireSubject(jwt);
        ActivityResponse created = activityService.trackActivity(request, subject, jwt.getTokenValue());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    public ResponseEntity<List<ActivityResponse>> getUserActivities(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(activityService.getUserActivities(requireSubject(jwt)));
    }

    @GetMapping("/{activityId}")
    public ResponseEntity<ActivityResponse> getActivity(
            @PathVariable String activityId,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(activityService.getActivityById(activityId, requireSubject(jwt)));
    }

    @PostMapping("/{activityId}/retry-ai")
    public ResponseEntity<ActivityResponse> retryAiProcessing(
            @PathVariable String activityId,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.accepted()
                .body(activityService.retryAiProcessing(activityId, requireSubject(jwt)));
    }

    private String requireSubject(Jwt jwt) {
        if (jwt == null || !StringUtils.hasText(jwt.getSubject())) {
            throw new AccessDeniedException("Authenticated JWT subject is required");
        }
        return jwt.getSubject().trim();
    }
}
