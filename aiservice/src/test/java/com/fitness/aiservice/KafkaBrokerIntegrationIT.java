package com.fitness.aiservice;

import com.fitness.aiservice.event.ActivityCreatedEvent;
import com.fitness.aiservice.models.ActivityType;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Live Apache Kafka broker round-trip integration check (invoked explicitly with -Dtest=KafkaBrokerIntegrationIT).
 */
class KafkaBrokerIntegrationIT {

    @Test
    void liveBrokerRoundTripWithActivityCreatedEventContract() throws Exception {
        String topic = "aerofit-it-" + UUID.randomUUID();
        String bootstrap = System.getProperty("kafka.bootstrap.servers", "localhost:9092");

        ActivityCreatedEvent outbound = ActivityCreatedEvent.builder()
                .eventId(UUID.randomUUID().toString())
                .eventType(ActivityCreatedEvent.EVENT_TYPE_ACTIVITY_CREATED)
                .eventVersion(ActivityCreatedEvent.SUPPORTED_VERSION)
                .activityId("act-live-1")
                .userId("user-live-1")
                .activityType(ActivityType.RUNNING)
                .duration(30)
                .caloriesBurned(310)
                .startTime(LocalDateTime.of(2026, 12, 29, 20, 15))
                .additionalMetrics(Map.of("distance", "5.0"))
                .occurredAt(Instant.now())
                .build();

        JacksonJsonSerializer<ActivityCreatedEvent> valueSerializer = new JacksonJsonSerializer<>();
        valueSerializer.setAddTypeInfo(false);

        try (KafkaProducer<String, ActivityCreatedEvent> producer = new KafkaProducer<>(
                Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap, ProducerConfig.ACKS_CONFIG, "all"),
                new StringSerializer(),
                valueSerializer)) {
            producer.send(new ProducerRecord<>(topic, outbound.getUserId(), outbound)).get();
        }

        Map<String, Object> consumerProps = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap,
                ConsumerConfig.GROUP_ID_CONFIG, "it-group-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class,
                ErrorHandlingDeserializer.KEY_DESERIALIZER_CLASS, StringDeserializer.class,
                ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS, JacksonJsonDeserializer.class,
                JacksonJsonDeserializer.USE_TYPE_INFO_HEADERS, false,
                JacksonJsonDeserializer.VALUE_DEFAULT_TYPE, ActivityCreatedEvent.class.getName(),
                JacksonJsonDeserializer.TRUSTED_PACKAGES, "com.fitness.activityservice.event,com.fitness.aiservice.event"
        );

        ActivityCreatedEvent received = null;
        try (KafkaConsumer<String, ActivityCreatedEvent> consumer = new KafkaConsumer<>(consumerProps)) {
            consumer.subscribe(Collections.singletonList(topic));
            long deadline = System.currentTimeMillis() + 15_000L;
            while (System.currentTimeMillis() < deadline && received == null) {
                ConsumerRecords<String, ActivityCreatedEvent> records = consumer.poll(Duration.ofMillis(500));
                for (ConsumerRecord<String, ActivityCreatedEvent> record : records) {
                    if (outbound.getEventId().equals(record.value().getEventId())) {
                        received = record.value();
                        assertEquals(outbound.getUserId(), record.key());
                        break;
                    }
                }
            }
        }

        assertNotNull(received);
        assertEquals(outbound.getActivityId(), received.getActivityId());
        assertEquals(ActivityType.RUNNING, received.getActivityType());
        assertEquals("5.0", received.getAdditionalMetrics().get("distance"));
    }
}
