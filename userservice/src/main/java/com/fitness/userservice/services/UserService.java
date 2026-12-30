package com.fitness.userservice.services;

import com.fitness.userservice.dto.RegisterRequest;
import com.fitness.userservice.dto.UserResponse;
import com.fitness.userservice.models.User;
import com.fitness.userservice.models.UserRole;
import com.fitness.userservice.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class UserService {

    // Temporary non-credential sentinel while legacy users.password column may still exist as NOT NULL in PostgreSQL.
    static final String OIDC_MANAGED_PASSWORD_SENTINEL = "OIDC_MANAGED";

    private final UserRepository repository;

    public UserResponse register(RegisterRequest request, String authenticatedSub, String tokenEmail) {
        if (!StringUtils.hasText(authenticatedSub)) {
            throw new AccessDeniedException("Authenticated subject is required");
        }
        String canonicalSub = authenticatedSub.trim();

        String requestedKeycloakId = trimToNull(request.getKeycloakId());
        if (requestedKeycloakId != null && !canonicalSub.equals(requestedKeycloakId)) {
            throw new AccessDeniedException("Cannot register or sync a different user identity");
        }

        String normalizedRequestEmail = normalizeEmail(request.getEmail());
        String normalizedTokenEmail = normalizeEmail(tokenEmail);
        if (normalizedTokenEmail != null && normalizedRequestEmail != null
                && !normalizedTokenEmail.equals(normalizedRequestEmail)) {
            throw new AccessDeniedException("Request email does not match authenticated token email");
        }

        String effectiveEmail = normalizedRequestEmail != null ? normalizedRequestEmail : normalizedTokenEmail;
        if (!StringUtils.hasText(effectiveEmail)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email is required");
        }

        String cleanFirstName = trimToNull(request.getFirstName());
        String cleanLastName = trimToNull(request.getLastName());

        Optional<User> byKeycloakId = repository.findByKeycloakId(canonicalSub);
        if (byKeycloakId.isPresent()) {
            User existing = byKeycloakId.get();
            if (backfillProfileFields(existing, cleanFirstName, cleanLastName)) {
                return saveWithConcurrencyRecovery(existing, canonicalSub, effectiveEmail);
            }
            return mapToResponse(existing);
        }

        Optional<User> byEmail = repository.findByEmail(effectiveEmail);
        if (byEmail.isPresent()) {
            User existingUser = byEmail.get();
            if (!StringUtils.hasText(existingUser.getKeycloakId())) {
                existingUser.setKeycloakId(canonicalSub);
                backfillProfileFields(existingUser, cleanFirstName, cleanLastName);
                return saveWithConcurrencyRecovery(existingUser, canonicalSub, effectiveEmail);
            }
            if (!canonicalSub.equals(existingUser.getKeycloakId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Email is already linked to another account");
            }
            return mapToResponse(existingUser);
        }

        User user = User.builder()
                .keycloakId(canonicalSub)
                .email(effectiveEmail)
                .firstName(cleanFirstName)
                .lastName(cleanLastName)
                .role(UserRole.USER)
                .password(OIDC_MANAGED_PASSWORD_SENTINEL)
                .build();

        return saveWithConcurrencyRecovery(user, canonicalSub, effectiveEmail);
    }

    public UserResponse getUserProfile(String userId, String authenticatedSub) {
        if (!StringUtils.hasText(authenticatedSub)) {
            throw new AccessDeniedException("Authenticated subject is required");
        }
        if (!StringUtils.hasText(userId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "User identifier is required");
        }
        String lookupId = userId.trim();
        String canonicalSub = authenticatedSub.trim();

        User user = repository.findByKeycloakId(lookupId)
                .or(() -> repository.findById(lookupId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        if (!canonicalSub.equals(user.getKeycloakId())) {
            throw new AccessDeniedException("Not authorized to access this user profile");
        }

        return mapToResponse(user);
    }

    public Boolean existByUserId(String userId) {
        if (!StringUtils.hasText(userId)) {
            return false;
        }
        String lookupId = userId.trim();
        log.debug("Checking user existence in user-service for subject {}", lookupId);
        return Boolean.TRUE.equals(repository.existsByKeycloakId(lookupId));
    }

    private UserResponse saveWithConcurrencyRecovery(User user, String canonicalSub, String effectiveEmail) {
        try {
            return mapToResponse(repository.save(user));
        } catch (DataIntegrityViolationException ex) {
            log.warn("Concurrent or conflicting user write detected for subject {}", canonicalSub);
            Optional<User> existingBySub = repository.findByKeycloakId(canonicalSub);
            if (existingBySub.isPresent()) {
                return mapToResponse(existingBySub.get());
            }
            Optional<User> existingByEmail = repository.findByEmail(effectiveEmail);
            if (existingByEmail.isPresent()) {
                User other = existingByEmail.get();
                if (canonicalSub.equals(other.getKeycloakId())) {
                    return mapToResponse(other);
                }
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Email is already linked to another account", ex);
            }
            throw new ResponseStatusException(HttpStatus.CONFLICT, "User already exists", ex);
        }
    }

    private boolean backfillProfileFields(User user, String firstName, String lastName) {
        boolean updated = false;
        if (!StringUtils.hasText(user.getFirstName()) && StringUtils.hasText(firstName)) {
            user.setFirstName(firstName);
            updated = true;
        }
        if (!StringUtils.hasText(user.getLastName()) && StringUtils.hasText(lastName)) {
            user.setLastName(lastName);
            updated = true;
        }
        return updated;
    }

    private String normalizeEmail(String email) {
        return StringUtils.hasText(email) ? email.trim().toLowerCase(Locale.ROOT) : null;
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private UserResponse mapToResponse(User user) {
        UserResponse userResponse = new UserResponse();
        userResponse.setId(user.getId());
        userResponse.setKeycloakId(user.getKeycloakId());
        userResponse.setEmail(user.getEmail());
        userResponse.setFirstName(user.getFirstName());
        userResponse.setLastName(user.getLastName());
        userResponse.setRole(user.getRole());
        userResponse.setCreatedAt(user.getCreatedAt());
        userResponse.setUpdatedAt(user.getUpdatedAt());
        return userResponse;
    }
}
