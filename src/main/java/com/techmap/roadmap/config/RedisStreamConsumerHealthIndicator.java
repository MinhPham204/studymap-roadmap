package com.techmap.roadmap.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.stream.PendingMessagesSummary;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Reports health for Redis stream consumption dependencies.
 */
@Component("redisStreamConsumer")
public class RedisStreamConsumerHealthIndicator implements HealthIndicator {

  private final RedisConnectionFactory connectionFactory;

  @Value("${app.redis.stream.key:roadmap-document-updates}")
  private String streamKey;

  @Value("${app.redis.stream.consumer-group:roadmap-group}")
  private String consumerGroup;

  @Value("${app.redis.stream.consumer-name:roadmap-consumer-1}")
  private String consumerName;

  public RedisStreamConsumerHealthIndicator(RedisConnectionFactory connectionFactory) {
    this.connectionFactory = connectionFactory;
  }

  @Override
  public Health health() {
    try (var connection = connectionFactory.getConnection()) {
      String ping = connection.ping();
      Long streamLength = connection.streamCommands().xLen(streamKey.getBytes(StandardCharsets.UTF_8));
      PendingMessagesSummary pendingSummary = connection.streamCommands()
          .xPending(streamKey.getBytes(StandardCharsets.UTF_8), consumerGroup);

      return Health.up()
          .withDetail("redisPing", ping)
          .withDetail("streamKey", streamKey)
          .withDetail("consumerGroup", consumerGroup)
          .withDetail("consumerName", consumerName)
          .withDetail("streamLength", streamLength)
          .withDetail("pendingMessages", pendingSummary.getTotalPendingMessages())
          .build();
    } catch (Exception ex) {
      return Health.down(ex)
          .withDetail("streamKey", streamKey)
          .withDetail("consumerGroup", consumerGroup)
          .withDetail("consumerName", consumerName)
          .build();
    }
  }
}
