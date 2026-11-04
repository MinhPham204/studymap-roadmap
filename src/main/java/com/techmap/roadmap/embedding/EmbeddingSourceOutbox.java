package com.techmap.roadmap.embedding;

import com.techmap.roadmap.entity.RoadMap;
import java.time.Clock;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Source update and its outbox pointer share a Mongo transaction when enabled. */
@Component
public class EmbeddingSourceOutbox {
    private final MongoTemplate mongo;
    private final TransactionTemplate transactions;
    private final boolean enabled;

    public EmbeddingSourceOutbox(MongoTemplate mongo, MongoDatabaseFactory factory,
            @Value("${app.embedding-sync.enabled:false}") boolean enabled) {
        this.mongo = mongo;
        this.transactions = new TransactionTemplate(new MongoTransactionManager(factory));
        this.enabled = enabled;
    }

    public <T extends RoadMap> T write(Supplier<T> operation) {
        if (!enabled) return operation.get();
        return transactions.execute(status -> {
            T saved = operation.get();
            if (saved == null) throw new IllegalStateException("Source write returned no roadmap");
            mongo.insert(EmbeddingOutboxEvent.pending(saved.getId(), saved.getSourceRevision(), Clock.systemUTC().instant()));
            return saved;
        });
    }

    public boolean isEnabled() { return enabled; }

    /** For conditional realtime updates: null means no committed source mutation. */
    public <T extends RoadMap> T writeIfPresent(Supplier<T> operation) {
        if (!enabled) return operation.get();
        return transactions.execute(status -> {
            T saved = operation.get();
            if (saved != null) {
                mongo.insert(EmbeddingOutboxEvent.pending(saved.getId(), saved.getSourceRevision(), Clock.systemUTC().instant()));
            }
            return saved;
        });
    }
}
