package com.techmap.roadmap.config;

import com.techmap.roadmap.event.RoadmapStreamProcessor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.stream.StreamMessageListenerContainer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

@Configuration
@Slf4j
public class RedisStreamConsumerConfig {

    @Value("${app.redis.stream.key:roadmap-document-updates}")
    private String streamKey;

    @Value("${app.redis.stream.consumer-group:roadmap-group}")
    private String consumerGroup;

    @Value("${app.redis.stream.consumer-name:roadmap-consumer-1}")
    private String consumerName;

    @Value("${spring.data.redis.host:localhost}")
    private String redisHost;

    @Value("${spring.data.redis.port:6379}")
    private int redisPort;

    private final RoadmapStreamProcessor processor;

    public RedisStreamConsumerConfig(RoadmapStreamProcessor processor) {
        this.processor = processor;
    }

    @Bean
    public StreamMessageListenerContainer<String, MapRecord<String, String, String>> streamMessageListenerContainer(
            RedisConnectionFactory connectionFactory) {

        log.info("Initializing Redis Stream consumer - redis: {}:{}, stream: {}, group: {}, consumer: {}",
                redisHost, redisPort, streamKey, consumerGroup, consumerName);

        // 1. Create consumer group if it doesn't exist
        createConsumerGroup(connectionFactory);

        // 2. Configure listener container options
        StreamMessageListenerContainer.StreamMessageListenerContainerOptions<String, MapRecord<String, String, String>> options = StreamMessageListenerContainer.StreamMessageListenerContainerOptions
                .builder()
                .pollTimeout(Duration.ofSeconds(1))
                .build();

        var container = StreamMessageListenerContainer.create(connectionFactory, options);

        // 3. Register consumer to receive messages
        container.receive(
                Consumer.from(consumerGroup, consumerName),
                StreamOffset.create(streamKey, ReadOffset.lastConsumed()),
                message -> {
                    try {
                        var eventData = new java.util.HashMap<String, String>(message.getValue());
                        eventData.put("_streamId", message.getId().getValue());
                        processor.processEvent(eventData);
                        // Acknowledge message after successful processing
                        try (var connection = connectionFactory.getConnection()) {
                            connection.streamCommands()
                                    .xAck(streamKey.getBytes(StandardCharsets.UTF_8), consumerGroup, message.getId());
                        }
                        log.debug("Acknowledged message {}", message.getId());
                    } catch (Exception e) {
                        log.error("Failed to process stream message {}: {}", message.getId(), e.getMessage(), e);
                        // Message stays in PEL for re-delivery
                    }
                });

        container.start();
        log.info("Redis Stream consumer started - stream: {}, group: {}, consumer: {}",
                streamKey, consumerGroup, consumerName);
        return container;
    }

    private void createConsumerGroup(RedisConnectionFactory factory) {
        try {
            factory.getConnection()
                    .streamCommands()
                    .xGroupCreate(streamKey.getBytes(StandardCharsets.UTF_8), consumerGroup, ReadOffset.latest(), true);
            log.info("Created consumer group '{}' on stream '{}'", consumerGroup, streamKey);
        } catch (RedisSystemException e) {
            if (isBusyGroupError(e)) {
                log.info("Consumer group '{}' already exists on stream '{}'", consumerGroup, streamKey);
                return;
            }

            log.error("Failed to create consumer group '{}' on stream '{}': {}",
                    consumerGroup, streamKey, e.getMessage(), e);
            throw e;
        }
    }

    private boolean isBusyGroupError(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            String message = current.getMessage();
            if (message != null && message.contains("BUSYGROUP")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}