package com.techmap.roadmap;

import com.techmap.roadmap.config.EmbeddingPendingStreamRecovery;
import com.techmap.roadmap.event.RoadmapStreamProcessor;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisStreamCommands;
import org.springframework.data.redis.connection.stream.ByteRecord;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.PendingMessage;
import org.springframework.data.redis.connection.stream.PendingMessages;
import org.springframework.data.redis.connection.stream.RecordId;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EmbeddingPendingStreamRecoveryTest {
    @Test void failureStaysPendingAndSuccessAcknowledgesReclaimedEntry() {
        var factory = mock(RedisConnectionFactory.class);
        var connection = mock(RedisConnection.class);
        var commands = mock(RedisStreamCommands.class);
        var processor = mock(RoadmapStreamProcessor.class);
        var record = mock(ByteRecord.class);
        var id = RecordId.of("100-1");
        when(factory.getConnection()).thenReturn(connection);
        when(connection.streamCommands()).thenReturn(commands);
        when(commands.xPending(any(byte[].class), eq("group"), any(Range.class), eq(100L)))
                .thenReturn(new PendingMessages("group", List.of(new PendingMessage(id, Consumer.from("group", "old"), Duration.ofMinutes(2), 1))));
        when(commands.xClaim(any(byte[].class), eq("group"), eq("new"), eq(Duration.ofSeconds(1)), eq(id))).thenReturn(List.of(record));
        when(record.getId()).thenReturn(id);
        when(record.getValue()).thenReturn(Map.of("roadmapId".getBytes(StandardCharsets.UTF_8), "r".getBytes(StandardCharsets.UTF_8)));
        doThrow(new IllegalStateException("temporary")).doReturn(null).when(processor).processEvent(anyMap());
        var recovery = new EmbeddingPendingStreamRecovery(factory, processor, "stream", "group", "new", 1000);
        recovery.recover();
        verify(commands, never()).xAck(any(byte[].class), anyString(), any(RecordId.class));
        recovery.recover();
        verify(commands).xAck(any(byte[].class), eq("group"), eq(id));
        verify(processor, times(2)).processEvent(argThat(event -> "100-1".equals(event.get("_streamId")) && "r".equals(event.get("roadmapId"))));
    }
}
