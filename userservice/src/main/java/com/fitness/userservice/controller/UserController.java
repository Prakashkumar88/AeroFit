package com.fitness.userservice.controller;

import com.fitness.userservice.dto.RegisterRequest;
import com.fitness.userservice.dto.UserResponse;
import com.fitness.userservice.services.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @Value("${app.security.internal-token:}")
    private String configuredInternalToken;

    @Value("${app.security.require-internal-token:false}")
    private boolean requireInternalToken;

    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(
            @Valid @RequestBody RegisterRequest registerRequest,
            @AuthenticationPrincipal Jwt jwt) {
        String subject = requireSubject(jwt);
        return ResponseEntity.ok(
                userService.register(registerRequest, subject, jwt.getClaimAsString("email"))
        );
    }

    @GetMapping("/me")
    public ResponseEntity<UserResponse> getCurrentUserProfile(@AuthenticationPrincipal Jwt jwt) {
        String subject = requireSubject(jwt);
        return ResponseEntity.ok(userService.getUserProfile(subject, subject));
    }

    @GetMapping("/{userId}")
    public ResponseEntity<UserResponse> getUserProfile(
            @PathVariable String userId,
            @AuthenticationPrincipal Jwt jwt) {
        String subject = requireSubject(jwt);
        return ResponseEntity.ok(userService.getUserProfile(userId, subject));
    }

    @GetMapping("/{userId}/validate")
    public ResponseEntity<Boolean> validateUser(
            @PathVariable String userId,
            @RequestHeader(value = "X-Internal-Service-Token", required = false) String providedInternalToken,
            @AuthenticationPrincipal Jwt jwt) {
        if ((requireInternalToken || StringUtils.hasText(configuredInternalToken))
                && !constantTimeEquals(configuredInternalToken, providedInternalToken)) {
            throw new AccessDeniedException("Missing or invalid internal service token");
        }
        String subject = requireSubject(jwt);
        if (!StringUtils.hasText(userId) || !userId.trim().equals(subject)) {
            throw new AccessDeniedException("Not authorized to validate another user identity");
        }
        return ResponseEntity.ok(userService.existByUserId(userId));
    }

    private String requireSubject(Jwt jwt) {
        if (jwt == null || !StringUtils.hasText(jwt.getSubject())) {
            throw new AccessDeniedException("Authenticated JWT subject is required");
        }
        return jwt.getSubject().trim();
    }

    private boolean constantTimeEquals(String expected, String actual) {
        if (!StringUtils.hasText(expected) || !StringUtils.hasText(actual)) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8)
        );
    }
}
