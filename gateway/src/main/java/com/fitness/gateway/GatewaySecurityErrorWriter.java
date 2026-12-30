package com.fitness.gateway;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Writes standardized JSON security error payloads for reactive 401 and 403 gateway responses.
 */
final class GatewaySecurityErrorWriter {

    private GatewaySecurityErrorWriter() {
    }

    static Mono<Void> write(
            ServerWebExchange exchange,
            ObjectMapper objectMapper,
            HttpStatus status,
            String message,
            boolean includeBearerChallenge) {
        ServerHttpResponse response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.empty();
        }
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        if (includeBearerChallenge) {
            response.getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", Instant.now().toString());
        body.put("status", status.value());
        body.put("error", status.getReasonPhrase());
        body.put("message", message);
        body.put("path", exchange.getRequest().getPath().value());

        byte[] jsonBytes = serialize(objectMapper, body, status, message);
        DataBuffer buffer = response.bufferFactory().wrap(jsonBytes);
        return response.writeWith(Mono.just(buffer));
    }

    private static byte[] serialize(
            ObjectMapper objectMapper,
            Map<String, Object> body,
            HttpStatus status,
            String message) {
        try {
            return objectMapper.writeValueAsBytes(body);
        } catch (Exception ex) {
            String fallback = "{\"status\":" + status.value() + ",\"error\":\"" + status.getReasonPhrase()
                    + "\",\"message\":\"" + message.replace("\"", "'") + "\"}";
            return fallback.getBytes(StandardCharsets.UTF_8);
        }
    }
}
