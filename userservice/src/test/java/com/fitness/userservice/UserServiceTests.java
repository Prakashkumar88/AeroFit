package com.fitness.userservice;

import com.fitness.userservice.dto.RegisterRequest;
import com.fitness.userservice.dto.UserResponse;
import com.fitness.userservice.models.User;
import com.fitness.userservice.models.UserRole;
import com.fitness.userservice.repository.UserRepository;
import com.fitness.userservice.services.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTests {

    @Mock
    private UserRepository repository;

    @InjectMocks
    private UserService userService;

    @Test
    void registerCreatesUserWithAuthenticatedSubjectAndNormalizesEmail() {
        RegisterRequest req = new RegisterRequest();
        req.setEmail("  Alice@Example.COM ");
        req.setFirstName("  Alice ");
        req.setLastName(" Smith ");

        when(repository.findByKeycloakId("sub-1")).thenReturn(Optional.empty());
        when(repository.findByEmail("alice@example.com")).thenReturn(Optional.empty());
        when(repository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId("uuid-1");
            return u;
        });

        UserResponse res = userService.register(req, "sub-1", "ALICE@example.com");

        assertEquals("uuid-1", res.getId());
        assertEquals("sub-1", res.getKeycloakId());
        assertEquals("alice@example.com", res.getEmail());
        assertEquals("Alice", res.getFirstName());
        assertEquals("Smith", res.getLastName());
        assertEquals(UserRole.USER, res.getRole());

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(repository).save(captor.capture());
        assertFalse(captor.getValue().toString().contains("OIDC_MANAGED"));
    }

    @Test
    void duplicateSyncBySameKeycloakIdIsIdempotent() {
        User existing = User.builder()
                .id("uuid-1")
                .keycloakId("sub-1")
                .email("alice@example.com")
                .password("OIDC_MANAGED")
                .role(UserRole.USER)
                .build();

        RegisterRequest req = new RegisterRequest();
        req.setEmail("alice@example.com");

        when(repository.findByKeycloakId("sub-1")).thenReturn(Optional.of(existing));

        UserResponse res = userService.register(req, "sub-1", "alice@example.com");

        assertEquals("uuid-1", res.getId());
        assertEquals("sub-1", res.getKeycloakId());
        verify(repository, never()).save(any());
    }

    @Test
    void existingKeycloakUserBackfillsMissingNames() {
        User existing = User.builder()
                .id("uuid-1")
                .keycloakId("sub-1")
                .email("alice@example.com")
                .role(UserRole.USER)
                .build();

        RegisterRequest req = new RegisterRequest();
        req.setEmail("alice@example.com");
        req.setFirstName("Alice");
        req.setLastName("Smith");

        when(repository.findByKeycloakId("sub-1")).thenReturn(Optional.of(existing));
        when(repository.save(existing)).thenReturn(existing);

        UserResponse res = userService.register(req, "sub-1", "alice@example.com");

        assertEquals("Alice", res.getFirstName());
        assertEquals("Smith", res.getLastName());
        verify(repository).save(existing);
    }

    @Test
    void legacyEmailRecordWithoutKeycloakIdIsSafelyBackfilled() {
        User legacy = User.builder()
                .id("uuid-legacy")
                .keycloakId(null)
                .email("alice@example.com")
                .password("legacy-hash")
                .role(UserRole.USER)
                .build();

        RegisterRequest req = new RegisterRequest();
        req.setEmail("alice@example.com");

        when(repository.findByKeycloakId("sub-1")).thenReturn(Optional.empty());
        when(repository.findByEmail("alice@example.com")).thenReturn(Optional.of(legacy));
        when(repository.save(legacy)).thenReturn(legacy);

        UserResponse res = userService.register(req, "sub-1", "alice@example.com");

        assertEquals("sub-1", res.getKeycloakId());
        verify(repository).save(legacy);
    }

    @Test
    void emailLinkedToDifferentSubjectThrowsConflict() {
        User other = User.builder()
                .id("uuid-2")
                .keycloakId("sub-other")
                .email("alice@example.com")
                .password("OIDC_MANAGED")
                .build();

        RegisterRequest req = new RegisterRequest();
        req.setEmail("alice@example.com");

        when(repository.findByKeycloakId("sub-1")).thenReturn(Optional.empty());
        when(repository.findByEmail("alice@example.com")).thenReturn(Optional.of(other));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> userService.register(req, "sub-1", "alice@example.com"));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void spoofedKeycloakIdOrEmailOrMissingSubIsRejected() {
        RegisterRequest spoofed = new RegisterRequest();
        spoofed.setEmail("alice@example.com");
        spoofed.setKeycloakId("sub-victim");

        assertThrows(AccessDeniedException.class,
                () -> userService.register(spoofed, "sub-attacker", "alice@example.com"));

        RegisterRequest emailMismatch = new RegisterRequest();
        emailMismatch.setEmail("victim@example.com");
        assertThrows(AccessDeniedException.class,
                () -> userService.register(emailMismatch, "sub-attacker", "attacker@example.com"));

        assertThrows(AccessDeniedException.class,
                () -> userService.register(emailMismatch, "   ", "attacker@example.com"));
    }

    @Test
    void missingEmailThrowsBadRequest() {
        RegisterRequest req = new RegisterRequest();
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> userService.register(req, "sub-1", null));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void concurrentDuplicateSaveRecoversViaFindByKeycloakId() {
        User persisted = User.builder()
                .id("uuid-1")
                .keycloakId("sub-1")
                .email("alice@example.com")
                .password("OIDC_MANAGED")
                .role(UserRole.USER)
                .build();

        RegisterRequest req = new RegisterRequest();
        req.setEmail("alice@example.com");

        when(repository.findByKeycloakId("sub-1"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(persisted));
        when(repository.findByEmail("alice@example.com")).thenReturn(Optional.empty());
        when(repository.save(any(User.class))).thenThrow(new DataIntegrityViolationException("duplicate"));

        UserResponse res = userService.register(req, "sub-1", "alice@example.com");
        assertEquals("sub-1", res.getKeycloakId());
    }

    @Test
    void concurrentEmailCollisionUnderDifferentSubjectThrowsConflict() {
        User other = User.builder()
                .id("uuid-2")
                .keycloakId("sub-other")
                .email("alice@example.com")
                .role(UserRole.USER)
                .build();

        RegisterRequest req = new RegisterRequest();
        req.setEmail("alice@example.com");

        when(repository.findByKeycloakId("sub-1")).thenReturn(Optional.empty());
        when(repository.findByEmail("alice@example.com"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(other));
        when(repository.save(any(User.class))).thenThrow(new DataIntegrityViolationException("uk_email"));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> userService.register(req, "sub-1", "alice@example.com"));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void databaseConnectionFailurePropagatesForGlobalHandler() {
        RegisterRequest req = new RegisterRequest();
        req.setEmail("alice@example.com");

        when(repository.findByKeycloakId("sub-1"))
                .thenThrow(new DataAccessResourceFailureException("connection refused"));

        assertThrows(DataAccessResourceFailureException.class,
                () -> userService.register(req, "sub-1", "alice@example.com"));
    }

    @Test
    void getUserProfileEnforcesOwnershipValidationAnd404() {
        User user = User.builder().id("uuid-1").keycloakId("sub-1").email("a@b.com").build();
        when(repository.findByKeycloakId("uuid-1")).thenReturn(Optional.empty());
        when(repository.findById("uuid-1")).thenReturn(Optional.of(user));

        assertThrows(AccessDeniedException.class, () -> userService.getUserProfile("uuid-1", "sub-2"));
        assertEquals("sub-1", userService.getUserProfile("uuid-1", "sub-1").getKeycloakId());

        when(repository.findByKeycloakId("missing")).thenReturn(Optional.empty());
        when(repository.findById("missing")).thenReturn(Optional.empty());
        ResponseStatusException notFound = assertThrows(ResponseStatusException.class,
                () -> userService.getUserProfile("missing", "sub-1"));
        assertEquals(HttpStatus.NOT_FOUND, notFound.getStatusCode());

        ResponseStatusException badId = assertThrows(ResponseStatusException.class,
                () -> userService.getUserProfile("  ", "sub-1"));
        assertEquals(HttpStatus.BAD_REQUEST, badId.getStatusCode());
    }

    @Test
    void existByUserIdHandlesBlankAndDelegatesTrimmedSubject() {
        assertFalse(userService.existByUserId("  "));
        when(repository.existsByKeycloakId("sub-1")).thenReturn(true);
        assertTrue(userService.existByUserId(" sub-1 "));
    }
}
