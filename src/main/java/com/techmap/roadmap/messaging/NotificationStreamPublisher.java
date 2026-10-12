package com.techmap.roadmap.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationStreamPublisher {

  private final StringRedisTemplate stringRedisTemplate;
  private final ObjectMapper objectMapper;

  @Value("${notification.stream.key:notification_stream}")
  private String notificationStreamKey;

  public void publish(NotificationEventMessage message) {
    Map<String, String> payload = new LinkedHashMap<>();
    payload.put("template_key", message.getTemplateKey());
    payload.put("origin_service", message.getOriginService());
    payload.put("receiver_user_id", message.getReceiverUserId());
    payload.put("reference_type", defaultString(message.getReferenceType()));
    payload.put("reference_id", defaultString(message.getReferenceId()));
    payload.put("metadata", serializeMetadata(message.getMetadata()));

    var recordId = stringRedisTemplate.opsForStream()
        .add(StreamRecords.mapBacked(payload).withStreamKey(notificationStreamKey));

    log.info("Published notification event to Redis Stream: templateKey={}, receiver={}, recordId={}",
        message.getTemplateKey(), message.getReceiverUserId(), recordId);
  }

  private String defaultString(String value) {
    return value != null ? value : "";
  }

  private String serializeMetadata(Map<String, String> metadata) {
    try {
      return objectMapper.writeValueAsString(metadata != null ? metadata : Map.of());
    } catch (JsonProcessingException exception) {
      throw new IllegalStateException("Failed to serialize notification metadata", exception);
    }
  }
}
