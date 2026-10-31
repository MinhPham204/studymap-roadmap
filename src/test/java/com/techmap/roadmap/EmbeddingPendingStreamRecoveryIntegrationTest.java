package com.techmap.roadmap;

import com.techmap.roadmap.config.EmbeddingPendingStreamRecovery;
import com.techmap.roadmap.event.RoadmapStreamProcessor;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "EMBEDDING_TEST_REDIS_PORT", matches = "[0-9]+")
class EmbeddingPendingStreamRecoveryIntegrationTest {
    private static byte[] b(String value) { return value.getBytes(StandardCharsets.UTF_8); }
    @Test void failedEntryRemainsPendingAndIsLaterRecovered() {
        var config = new RedisStandaloneConfiguration("127.0.0.1", Integer.parseInt(System.getenv("EMBEDDING_TEST_REDIS_PORT")));
        config.setDatabase(15);
        var factory = new LettuceConnectionFactory(config); factory.afterPropertiesSet(); factory.start();
        try (var connection = factory.getConnection()) {
            if (connection.serverCommands().dbSize() != 0) throw new IllegalStateException("Isolated Redis DB must be empty");
            byte[] key = b("embedding-isolated-stream");
            connection.execute("XGROUP", b("CREATE"), key, b("isolated-group"), b("0"), b("MKSTREAM"));
            byte[] id = (byte[]) connection.execute("XADD", key, b("*"), b("roadmapId"), b("test"));
            connection.execute("XREADGROUP", b("GROUP"), b("isolated-group"), b("old"), b("COUNT"), b("1"), b("STREAMS"), key, b(">"));
            connection.execute("XCLAIM", key, b("isolated-group"), b("old"), b("0"), id, b("IDLE"), b("2000"));
            var processor = mock(RoadmapStreamProcessor.class);
            doThrow(new IllegalStateException("failed write")).doNothing().when(processor).processEvent(anyMap());
            var recovery = new EmbeddingPendingStreamRecovery(factory, processor, "embedding-isolated-stream", "isolated-group", "new", 1000);
            recovery.recover();
            assertThat(connection.streamCommands().xPending(key, "isolated-group").getTotalPendingMessages()).isEqualTo(1);
            connection.execute("XCLAIM", key, b("isolated-group"), b("new"), b("0"), id, b("IDLE"), b("2000"));
            recovery.recover();
            assertThat(connection.streamCommands().xPending(key, "isolated-group").getTotalPendingMessages()).isZero();
            verify(processor, times(2)).processEvent(anyMap());
        } finally { factory.destroy(); }
    }
}
