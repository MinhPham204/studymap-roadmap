package com.techmap.roadmap.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.roadmap.event.RoadmapStreamProcessor;
import com.techmap.roadmap.event.RoadmapStreamEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.Map;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.*;

/** Opt-in Redis integration; uses a unique stream and never touches application keys. */
@EnabledIfEnvironmentVariable(named = "A1_LIVE_REDIS_PORT", matches = "[0-9]+")
class RedisStreamRecoveryIntegrationTest {
    @Test void failedWriteRemainsPendingAndRestartedConsumerReclaimsThenAcknowledges() {
        var factory = new LettuceConnectionFactory(new RedisStandaloneConfiguration("localhost",
                Integer.parseInt(System.getenv("A1_LIVE_REDIS_PORT"))));
        factory.afterPropertiesSet();
        var redis = new StringRedisTemplate(factory);
        redis.afterPropertiesSet();
        String key = "test:a1:stream:" + UUID.randomUUID();
        String group = "test-group";
        String roadmapId = "test-roadmap-" + UUID.randomUUID();
        String requestId = "test-request-" + UUID.randomUUID();
        String durableKey = "roadmap:checkpoint-durable:" + roadmapId + ":" + requestId;
        try {
            redis.opsForStream().add(MapRecord.create(key, Map.of("eventType", "DRAFT_CHECKPOINT", "roadmapId", roadmapId)));
            redis.opsForStream().createGroup(key, ReadOffset.from("0-0"), group);
            var processor = mock(RoadmapStreamProcessor.class);
            var saved = RoadmapStreamEvent.builder().roadmapId(roadmapId).checkpointId(roadmapId + ":1")
                    .checkpointSequence("1").publishRequestId(requestId).build();
            doThrow(new IllegalStateException("simulated Mongo failure")).doReturn(saved)
                    .when(processor).processEvent(anyMap());
            var first = config(processor, redis, key, group, "before-restart");
            var records = redis.opsForStream().read(Consumer.from(group, "before-restart"),
                    StreamReadOptions.empty().count(1), StreamOffset.create(key, ReadOffset.lastConsumed()));
            assertThat(records).hasSize(1);
            ReflectionTestUtils.invokeMethod(first, "processAndAcknowledge", records.get(0));
            assertThat(redis.opsForStream().pending(key, group).getTotalPendingMessages()).isEqualTo(1);
            assertThat(redis.opsForValue().get(durableKey)).isNull();
            var restarted = config(processor, redis, key, group, "after-restart");
            restarted.recoverAbandonedPendingMessages();
            assertThat(redis.opsForStream().pending(key, group).getTotalPendingMessages()).isZero();
            assertThat(redis.opsForStream().size(key)).isZero();
            assertThat(redis.opsForValue().get(durableKey)).contains(roadmapId + ":1");
            verify(processor, times(2)).processEvent(anyMap());
        } finally {
            redis.delete(key);
            redis.delete(durableKey);
            factory.destroy();
        }
    }

    @Test void acknowledgedEntryIsRetainedWhileAnotherGroupMayNeedIt() {
        var factory = new LettuceConnectionFactory(new RedisStandaloneConfiguration("localhost",
                Integer.parseInt(System.getenv("A1_LIVE_REDIS_PORT"))));
        factory.afterPropertiesSet();
        var redis = new StringRedisTemplate(factory);
        redis.afterPropertiesSet();
        String key = "test:a1:stream:" + UUID.randomUUID();
        try {
            redis.opsForStream().add(MapRecord.create(key, Map.of("eventType", "DOCUMENT_UPDATED", "roadmapId", "r1")));
            redis.opsForStream().createGroup(key, ReadOffset.from("0-0"), "first");
            redis.opsForStream().createGroup(key, ReadOffset.from("0-0"), "second");
            var processor = mock(RoadmapStreamProcessor.class);
            var config = config(processor, redis, key, "first", "consumer");
            var records = redis.opsForStream().read(Consumer.from("first", "consumer"),
                    StreamReadOptions.empty().count(1), StreamOffset.create(key, ReadOffset.lastConsumed()));
            ReflectionTestUtils.invokeMethod(config, "processAndAcknowledge", records.get(0));
            assertThat(redis.opsForStream().pending(key, "first").getTotalPendingMessages()).isZero();
            assertThat(redis.opsForStream().size(key)).isEqualTo(1);
        } finally {
            redis.delete(key);
            factory.destroy();
        }
    }

    private RedisStreamConsumerConfig config(RoadmapStreamProcessor processor, StringRedisTemplate redis,
            String key, String group, String consumer) {
        var config = new RedisStreamConsumerConfig(processor, redis, new ObjectMapper());
        ReflectionTestUtils.setField(config, "streamKey", key);
        ReflectionTestUtils.setField(config, "consumerGroup", group);
        ReflectionTestUtils.setField(config, "consumerName", consumer);
        ReflectionTestUtils.setField(config, "pendingMinIdleMs", 0L);
        ReflectionTestUtils.setField(config, "pendingRecoveryBatchSize", 10L);
        return config;
    }
}
