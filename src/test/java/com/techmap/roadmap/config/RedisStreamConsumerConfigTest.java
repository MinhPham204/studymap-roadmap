package com.techmap.roadmap.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.roadmap.event.RoadmapStreamProcessor;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

class RedisStreamConsumerConfigTest {
    @Test
    void suppliesTheTrustedRedisEntryIdAndOverridesAnyPayloadId() {
        var processor = mock(RoadmapStreamProcessor.class);
        var redis = mock(StringRedisTemplate.class);
        var config = new RedisStreamConsumerConfig(processor, redis, new ObjectMapper());
        var record = MapRecord.create("test-stream", Map.of(
                "eventType", "DOCUMENT_UPDATED", "roadmapId", "test-roadmap", "_streamId", "999999-0"))
                .withId(RecordId.of("123-4"));
        // Stop before XACK: this test checks the dispatch boundary without any real Redis connection.
        doThrow(new IllegalStateException("simulated persistence failure")).when(processor).processEvent(any());

        ReflectionTestUtils.invokeMethod(config, "processAndAcknowledge", record);

        verify(processor).processEvent(argThat(event -> "123-4".equals(event.get("_streamId"))
                && "test-roadmap".equals(event.get("roadmapId"))));
        verifyNoInteractions(redis);
    }
}
