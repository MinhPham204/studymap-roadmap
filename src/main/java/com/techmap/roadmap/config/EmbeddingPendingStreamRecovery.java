package com.techmap.roadmap.config;

import com.techmap.roadmap.event.RoadmapStreamProcessor;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Reclaims old pending Redis entries; never acknowledges an unsuccessful source write. */
@Component
@ConditionalOnProperty(name = "app.embedding-sync.enabled", havingValue = "true")
public class EmbeddingPendingStreamRecovery {
    private static final Logger log = LoggerFactory.getLogger(EmbeddingPendingStreamRecovery.class);
    private final RedisConnectionFactory redis;
    private final RoadmapStreamProcessor processor;
    private final String stream;
    private final String group;
    private final String consumer;
    private final Duration minIdle;
    private String cursor;

    public EmbeddingPendingStreamRecovery(RedisConnectionFactory redis, RoadmapStreamProcessor processor,
            @Value("${app.redis.stream.key:roadmap-document-updates}") String stream,
            @Value("${app.redis.stream.consumer-group:roadmap-group}") String group,
            @Value("${app.redis.stream.consumer-name:roadmap-consumer-1}") String consumer,
            @Value("${app.embedding-sync.redis-reclaim-idle-ms:60000}") long minIdleMillis) {
        if (minIdleMillis < 1000) throw new IllegalArgumentException("Reclaim idle must be at least 1000 ms");
        this.redis = redis; this.processor = processor; this.stream = stream; this.group = group;
        this.consumer = consumer; this.minIdle = Duration.ofMillis(minIdleMillis);
    }

    @Scheduled(fixedDelayString = "${app.embedding-sync.redis-reclaim-interval-ms:30000}")
    public synchronized void recover() {
        byte[] key = stream.getBytes(StandardCharsets.UTF_8);
        try (var connection = redis.getConnection()) {
            var commands = connection.streamCommands();
            Range<String> range = cursor == null ? Range.unbounded()
                    : Range.of(Range.Bound.exclusive(cursor), Range.Bound.unbounded());
            var pending = commands.xPending(key, group, range, 100L);
            if (pending == null || pending.isEmpty()) { cursor = null; return; }
            int scanned = 0;
            for (var entry : pending) {
                scanned++; cursor = entry.getIdAsString();
                if (entry.getElapsedTimeSinceLastDelivery().compareTo(minIdle) < 0) continue;
                var claimed = commands.xClaim(key, group, consumer, minIdle, RecordId.of(entry.getIdAsString()));
                if (claimed == null) continue;
                for (var record : claimed) {
                    try {
                        var event = new HashMap<String, String>();
                        record.getValue().forEach((k, v) -> event.put(new String(k, StandardCharsets.UTF_8), new String(v, StandardCharsets.UTF_8)));
                        event.put("_streamId", record.getId().getValue());
                        processor.processEvent(event);
                        commands.xAck(key, group, record.getId());
                    } catch (RuntimeException failure) {
                        log.warn("Pending roadmap stream entry {} could not be processed", record.getId());
                    }
                }
            }
            if (scanned < 100) cursor = null;
        } catch (RuntimeException failure) {
            log.warn("Pending roadmap stream recovery failed; will retry");
        }
    }
}
