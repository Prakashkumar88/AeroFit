package com.fitness.aiservice.config;

import com.fitness.aiservice.event.ActivityCreatedEvent;
import com.fitness.aiservice.exception.InvalidActivityEventException;
import com.fitness.aiservice.exception.PermanentAiException;
import com.fitness.aiservice.service.ActivityMessageListener;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.util.backoff.FixedBackOff;

import java.util.HashMap;
import java.util.Map;

@Configuration
@ConditionalOnBean(ConsumerFactory.class)
@Slf4j
public class KafkaConsumerConfig {

    @Bean
    public ProducerFactory<Object, Object> dltProducerFactory(
            @Value("${spring.kafka.bootstrap-servers:localhost:9092}") String bootstrapServers) {
        Map<String, Object> props = new HashMap<>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ProducerConfig.ACKS_CONFIG, "all");

        JacksonJsonSerializer<Object> jsonSerializer = new JacksonJsonSerializer<>();
        jsonSerializer.setAddTypeInfo(false);

        DelegatingByTypeSerializer keySerializer = new DelegatingByTypeSerializer(
                Map.of(
                        byte[].class, new ByteArraySerializer(),
                        String.class, new StringSerializer()
                ),
                true
        );

        DelegatingByTypeSerializer valueSerializer = new DelegatingByTypeSerializer(
                Map.of(
                        byte[].class, new ByteArraySerializer(),
                        String.class, new StringSerializer(),
                        Object.class, jsonSerializer
                ),
                true
        );

        return new DefaultKafkaProducerFactory<>(props, keySerializer, valueSerializer);
    }

    @Bean
    public KafkaTemplate<Object, Object> dltKafkaTemplate(ProducerFactory<Object, Object> dltProducerFactory) {
        return new KafkaTemplate<>(dltProducerFactory);
    }

    @Bean
    public CommonErrorHandler kafkaErrorHandler(
            KafkaTemplate<Object, Object> dltKafkaTemplate,
            ObjectProvider<ActivityMessageListener> listenerProvider,
            @Value("${app.kafka.retry.interval-ms:2000}") long retryIntervalMs,
            @Value("${app.kafka.retry.max-attempts:2}") long maxRetryAttempts) {

        DeadLetterPublishingRecoverer publishingRecoverer = new DeadLetterPublishingRecoverer(
                dltKafkaTemplate,
                (record, ex) -> new TopicPartition(record.topic() + ".DLT", record.partition())
        );

        DefaultErrorHandler errorHandler = new DefaultErrorHandler(
                (ConsumerRecord<?, ?> record, Exception ex) -> {
                    ActivityMessageListener listener = listenerProvider.getIfAvailable();
                    if (listener != null && record.value() instanceof ActivityCreatedEvent event) {
                        String message = ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage();
                        listener.markFailedAfterRetriesExhausted(event, message);
                    }
                    log.error("Routing failed record from topic {} partition {} offset {} to DLT: {}",
                            record.topic(), record.partition(), record.offset(), ex.getMessage());
                    publishingRecoverer.accept(record, ex);
                },
                new FixedBackOff(Math.max(0L, retryIntervalMs), Math.max(0L, maxRetryAttempts))
        );

        errorHandler.addNotRetryableExceptions(
                InvalidActivityEventException.class,
                PermanentAiException.class,
                DeserializationException.class
        );

        return errorHandler;
    }
}
