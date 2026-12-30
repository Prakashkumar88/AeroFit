package com.fitness.activityservice;

import com.fitness.activityservice.service.UserValidationService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserValidationServiceTests {

    private UserValidationService serviceWithResponder(ExchangeFunction exchangeFunction) {
        WebClient client = WebClient.builder().baseUrl("http://USER-SERVICE").exchangeFunction(exchangeFunction).build();
        UserValidationService service = new UserValidationService(client);
        ReflectionTestUtils.setField(service, "internalToken", "internal-secret");
        return service;
    }

    @Test
    void validateUserForwardsBearerAndInternalTokenAndReturnsTrue() {
        AtomicReference<HttpHeaders> capturedHeaders = new AtomicReference<>();
        UserValidationService service = serviceWithResponder(request -> {
            capturedHeaders.set(request.headers());
            return Mono.just(ClientResponse.create(HttpStatus.OK)
                    .header(HttpHeaders.CONTENT_TYPE, "application/json")
                    .body("true")
                    .build());
        });

        assertTrue(service.validateUser(" user-a ", "jwt-123"));
        assertEquals("Bearer jwt-123", capturedHeaders.get().getFirst(HttpHeaders.AUTHORIZATION));
        assertEquals("internal-secret", capturedHeaders.get().getFirst("X-Internal-Service-Token"));
    }

    @Test
    void validateUserReturnsFalseOnBlankOrClientErrorAnd503OnServerOutage() {
        UserValidationService serviceNotFound = serviceWithResponder(request ->
                Mono.just(ClientResponse.create(HttpStatus.NOT_FOUND).build()));
        assertFalse(serviceNotFound.validateUser("   ", "jwt"));
        assertFalse(serviceNotFound.validateUser("user-a", "jwt"));

        UserValidationService serviceDown = serviceWithResponder(request ->
                Mono.just(ClientResponse.create(HttpStatus.SERVICE_UNAVAILABLE).build()));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> serviceDown.validateUser("user-a", "jwt"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
    }
}
