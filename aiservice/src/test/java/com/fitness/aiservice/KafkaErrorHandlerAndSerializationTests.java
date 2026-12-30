package com.fitness.aiservice;

import com.fitness.aiservice.config.KafkaConsumerConfig;
import com.fitness.aiservice.event.ActivityCreatedEvent;
import com.fitness.aiservice.exception.InvalidActivityEventException;
import com.fitness.aiservice.exception.PermanentAiException;
import com.fitness.aiservice.exception.TemporaryAiException;
import com.fitness.aiservice.models.ActivityType;
import com.fitness.aiservice.service.ActivityMessageListener;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KafkaErrorHandlerAndSerializationTests {

    @Test
    void producerSerializerAndErrorHandlingConsumerDeserializerAreCompatible() {
        ActivityCreatedEvent outbound = ActivityCreatedEvent.builder()
                .eventId("evt-123")
                .eventType(ActivityCreatedEvent.EVENT_TYPE_ACTIVITY_CREATED)
                .eventVersion(ActivityCreatedEvent.SUPPORTED_VERSION)
                .activityId("act-123")
                .userId("user-123")
                .activityType(ActivityType.CYCLING)
                .duration(45)
                .caloriesBurned(500)
                .startTime(LocalDateTime.of(2026, 12, 29, 20, 0))
                .additionalMetrics(Map.of("avgSpeed", "24.5"))
                .occurredAt(Instant.parse("2026-12-29T14:30:00Z"))
                .build();

        byte[] serializedBytes;
        try (JacksonJsonSerializer<ActivityCreatedEvent> serializer = new JacksonJsonSerializer<>()) {
            serializer.setAddTypeInfo(false);
            serializedBytes = serializer.serialize("activity-events", new RecordHeaders(), outbound);
        }

        try (ErrorHandlingDeserializer<ActivityCreatedEvent> deserializer = new ErrorHandlingDeserializer<>()) {
            deserializer.configure(Map.of(
                    ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS, JacksonJsonDeserializer.class.getName(),
                    JacksonJsonDeserializer.USE_TYPE_INFO_HEADERS, false,
                    JacksonJsonDeserializer.VALUE_DEFAULT_TYPE, ActivityCreatedEvent.class.getName(),
                    JacksonJsonDeserializer.TRUSTED_PACKAGES, "com.fitness.activityservice.event,com.fitness.aiservice.event"
            ), false);

            RecordHeaders headers = new RecordHeaders();
            ActivityCreatedEvent inbound = deserializer.deserialize("activity-events", headers, serializedBytes);
            assertNotNull(inbound);
            assertEquals("evt-123", inbound.getEventId());
            assertEquals("act-123", inbound.getActivityId());
            assertEquals("user-123", inbound.getUserId());
            assertEquals(ActivityType.CYCLING, inbound.getActivityType());
            assertEquals("24.5", inbound.getAdditionalMetrics().get("avgSpeed"));

            RecordHeaders poisonHeaders = new RecordHeaders();
            ActivityCreatedEvent malformed = deserializer.deserialize(
                    "activity-events", poisonHeaders, "{not-valid-json".getBytes(StandardCharsets.UTF_8));
            assertNull(malformed);
            assertTrue(poisonHeaders.iterator().hasNext());
        }

        try (ErrorHandlingDeserializer<String> keyDeserializer = new ErrorHandlingDeserializer<>(new StringDeserializer())) {
            assertEquals("user-123", keyDeserializer.deserialize("activity-events", "user-123".getBytes(StandardCharsets.UTF_8)));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void retryableExceptionsExhaustRetriesThenMarkFailedAndRouteToDlt() {
        KafkaTemplate<Object, Object> dltTemplate = mock(KafkaTemplate.class);
        when(dltTemplate.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));

        ActivityMessageListener listener = mock(ActivityMessageListener.class);
        ObjectProvider<ActivityMessageListener> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(listener);

        KafkaConsumerConfig config = new KafkaConsumerConfig();
        DefaultErrorHandler errorHandler = assertInstanceOf(
                DefaultErrorHandler.class,
                config.kafkaErrorHandler(dltTemplate, provider, 1L, 2L)
        );

        ActivityCreatedEvent event = ActivityCreatedEvent.builder()
                .eventId("evt-temp")
                .activityId("act-temp")
                .userId("user-1")
                .build();
        ConsumerRecord<String, ActivityCreatedEvent> record =
                new ConsumerRecord<>("activity-events", 0, 10L, "user-1", event);

        Consumer<?, ?> consumer = mock(Consumer.class);
        MessageListenerContainer container = mock(MessageListenerContainer.class);

        // Attempt 1 & 2 throw RecordInRetryException (package-private RuntimeException) with TemporaryAiException cause before DLT recovery.
        RuntimeException retry1 = assertThrows(RuntimeException.class,
                () -> errorHandler.handleRemaining(new TemporaryAiException("429 rate limited"), java.util.List.of(record), consumer, container));
        assertInstanceOf(TemporaryAiException.class, retry1.getCause());
        verify(dltTemplate, never()).send(any(ProducerRecord.class));

        RuntimeException retry2 = assertThrows(RuntimeException.class,
                () -> errorHandler.handleRemaining(new TemporaryAiException("429 rate limited"), java.util.List.of(record), consumer, container));
        assertInstanceOf(TemporaryAiException.class, retry2.getCause());
        verify(dltTemplate, never()).send(any(ProducerRecord.class));

        errorHandler.handleRemaining(new TemporaryAiException("429 rate limited"), java.util.List.of(record), consumer, container);
        verify(listener).markFailedAfterRetriesExhausted(event, "429 rate limited");
        verify(dltTemplate).send(any(ProducerRecord.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void nonRetryableExceptionsRouteImmediatelyToDltWithoutRetries() {
        KafkaTemplate<Object, Object> dltTemplate = mock(KafkaTemplate.class);
        when(dltTemplate.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));

        ActivityMessageListener listener = mock(ActivityMessageListener.class);
        ObjectProvider<ActivityMessageListener> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(listener);

        KafkaConsumerConfig config = new KafkaConsumerConfig();
        DefaultErrorHandler errorHandler = assertInstanceOf(
                DefaultErrorHandler.class,
                config.kafkaErrorHandler(dltTemplate, provider, 1L, 2L)
        );

        Consumer<?, ?> consumer = mock(Consumer.class);
        MessageListenerContainer container = mock(MessageListenerContainer.class);

        ActivityCreatedEvent event = ActivityCreatedEvent.builder()
                .eventId("evt-perm")
                .activityId("act-perm")
                .userId("user-1")
                .build();
        ConsumerRecord<String, ActivityCreatedEvent> record =
                new ConsumerRecord<>("activity-events", 0, 11L, "user-1", event);

        errorHandler.handleRemaining(new PermanentAiException("Invalid Gemini model"), java.util.List.of(record), consumer, container);
        verify(dltTemplate).send(any(ProducerRecord.class));
        verify(listener).markFailedAfterRetriesExhausted(event, "Invalid Gemini model");

        ConsumerRecord<String, ActivityCreatedEvent> badEventRecord =
                new ConsumerRecord<>("activity-events", 0, 12L, "user-1", event);
        errorHandler.handleRemaining(new InvalidActivityEventException("Bad version"), java.util.List.of(badEventRecord), consumer, container);

        ConsumerRecord<String, byte[]> poisonRecord =
                new ConsumerRecord<>("activity-events", 0, 13L, "user-1", "bad-bytes".getBytes(StandardCharsets.UTF_8));
        errorHandler.handleRemaining(
                new DeserializationException("Poison payload", "bad-bytes".getBytes(StandardCharsets.UTF_8), false, new RuntimeException("bad")),
                java.util.List.of(poisonRecord), consumer, container);

        verify(dltTemplate, org.mockito.Mockito.times(3)).send(any(ProducerRecord.class));
        errorHandler.clearThreadState();
        assertEquals("activity-events.DLT", new TopicPartition("activity-events.DLT", 0).topic());
    }
}
