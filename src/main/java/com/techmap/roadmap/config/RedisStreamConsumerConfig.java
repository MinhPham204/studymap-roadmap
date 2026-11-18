package com.techmap.roadmap.config;

import com.techmap.roadmap.event.RoadmapStreamProcessor;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.roadmap.event.RoadmapStreamEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.stream.StreamMessageListenerContainer;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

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

    @Value("${app.redis.stream.pending-min-idle-ms:30000}")
    private long pendingMinIdleMs;

    @Value("${app.redis.stream.pending-recovery-batch-size:100}")
    private long pendingRecoveryBatchSize;

    private final RoadmapStreamProcessor processor;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public RedisStreamConsumerConfig(RoadmapStreamProcessor processor, StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper) {
        this.processor = processor;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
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
                this::processAndAcknowledge);

        container.start();
        log.info("Redis Stream consumer started - stream: {}, group: {}, consumer: {}",
                streamKey, consumerGroup, consumerName);
        return container;
    }

    @Scheduled(fixedDelayString = "${app.redis.stream.pending-recovery-interval-ms:5000}")
    public void recoverAbandonedPendingMessages() {
        try {
            PendingMessages pending = redisTemplate.opsForStream()
                    .pending(streamKey, consumerGroup, Range.unbounded(), pendingRecoveryBatchSize);
            RecordId[] reclaimable = pending.stream()
                    .filter(message -> message.getElapsedTimeSinceLastDelivery().toMillis() >= pendingMinIdleMs)
                    .map(PendingMessage::getId)
                    .toArray(RecordId[]::new);
            if (reclaimable.length == 0) return;

            List<MapRecord<String, Object, Object>> claimed = redisTemplate.opsForStream()
                    .claim(streamKey, consumerGroup, consumerName, Duration.ofMillis(pendingMinIdleMs), reclaimable);
            claimed.forEach(this::processAndAcknowledge);
        } catch (Exception e) {
            log.warn("Pending Redis stream recovery failed: {}", e.getMessage());
        }
    }

    private void processAndAcknowledge(MapRecord<String, ?, ?> message) {
        try {
            java.util.Map<String, String> eventData = new java.util.HashMap<>();
            message.getValue().forEach((key, value) -> eventData.put(
                    key.toString(), value == null ? null : value.toString()));
            // Ordering must use the Redis entry id, never a value supplied in the payload.
            eventData.put("_streamId", message.getId().getValue());
            RoadmapStreamEvent durableCheckpoint = processor.processEvent(eventData);
            // Acknowledge the editor only after the Mongo write, but before XACK so
            // a Redis/pubsub failure leaves the stream entry reclaimable for retry.
            if (durableCheckpoint != null) publishCheckpointAcknowledgement(durableCheckpoint);
            Long acknowledged;
            try (var connection = redisTemplate.getConnectionFactory().getConnection()) {
                acknowledged = connection.streamCommands()
                        .xAck(streamKey.getBytes(StandardCharsets.UTF_8), consumerGroup, message.getId());
            }
            if (acknowledged != null && acknowledged > 0) {
                deleteAcknowledgedEventWhenSafe(message.getId());
                log.debug("Acknowledged message {}", message.getId());
            }
        } catch (Exception e) {
            log.error("Failed to process stream message {}: {}", message.getId(), e.getMessage(), e);
            // The message remains pending and is reclaimed after the configured idle period.
        }
    }

    private void deleteAcknowledgedEventWhenSafe(RecordId recordId) {
        try {
            StreamInfo.XInfoGroups groups = redisTemplate.opsForStream().groups(streamKey);
            boolean hasOtherGroups = groups.stream().anyMatch(group -> !consumerGroup.equals(group.groupName()));
            if (!hasOtherGroups) redisTemplate.opsForStream().delete(streamKey, recordId.getValue());
        } catch (Exception e) {
            log.warn("Could not trim acknowledged stream item {}: {}", recordId, e.getMessage());
        }
    }

    private void publishCheckpointAcknowledgement(RoadmapStreamEvent event) throws Exception {
        String payload = objectMapper.writeValueAsString(java.util.Map.of(
                "roadmapId", event.getRoadmapId(),
                "checkpointId", event.getCheckpointId(),
                "checkpointSequence", event.getCheckpointSequence(),
                "stateVector", event.getStateVector() == null ? "" : event.getStateVector(),
                "publishRequestId", event.getPublishRequestId() == null ? "" : event.getPublishRequestId()));
        if (event.getPublishRequestId() != null && !event.getPublishRequestId().isBlank()) {
            redisTemplate.opsForValue().set("roadmap:checkpoint-durable:" + event.getRoadmapId()
                    + ":" + event.getPublishRequestId(), payload, Duration.ofMinutes(10));
        }
        redisTemplate.convertAndSend("roadmap-draft-checkpoint-acks", payload);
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
