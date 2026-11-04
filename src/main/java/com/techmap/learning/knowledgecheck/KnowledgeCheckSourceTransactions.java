package com.techmap.learning.knowledgecheck;
import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraft.*;
import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraftService.*;
import com.techmap.roadmap.entity.RoadMap;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.beans.factory.annotation.Autowired;

/** Requires a transaction-capable Mongo deployment. Never falls back to a non-atomic write. */
@Component
public class KnowledgeCheckSourceTransactions {
    private final MongoTemplate mongo;
    private final TransactionOperations transactions;
    @Autowired
    public KnowledgeCheckSourceTransactions(MongoTemplate mongo, MongoDatabaseFactory factory) {
        this(mongo, new TransactionTemplate(new MongoTransactionManager(factory)));
    }
    KnowledgeCheckSourceTransactions(MongoTemplate mongo, TransactionOperations transactions) {
        this.mongo = mongo; this.transactions = transactions;
    }
    public <T> T write(String owner, SourceRef source, Supplier<T> work) {
        return transactions.execute(status -> {
            var criteria = Criteria.where("_id").is(source.roadmapId()).and("ownerId").is(owner)
                    .and("is_deleted").is(false);
            if (source.kind() == SourceKind.DRAFT) {
                criteria.and("nodes.nodeId").is(source.nodeId());
                String revision = source.revision().split(":", 3)[0];
                if (!revision.matches("draft-r(legacy|[0-9]+)")) throw new DraftException(Reason.SOURCE_CHANGED);
                criteria.and("sourceRevision").is(revision.equals("draft-rlegacy") ? null
                        : Long.valueOf(revision.substring("draft-r".length())));
            }
            var updated = mongo.updateFirst(Query.query(criteria), new Update().inc("knowledgeCheckFence", 1L), RoadMap.class);
            if (updated.getMatchedCount() != 1) throw new DraftException(Reason.SOURCE_CHANGED);
            T result = work.get();
            if (Boolean.FALSE.equals(result)) status.setRollbackOnly();
            return result;
        });
    }
    public DraftStore guard(DraftStore delegate) {
        return new DraftStore() {
            public java.util.Optional<KnowledgeCheckDraft> find(String id) { return delegate.find(id); }
            public boolean insert(KnowledgeCheckDraft d) { return write(d.ownerId(), d.source(), () -> delegate.insert(d)); }
            public boolean update(KnowledgeCheckDraft old, KnowledgeCheckDraft d) { return write(d.ownerId(), d.source(), () -> delegate.update(old, d)); }
            public boolean replace(KnowledgeCheckDraft old, KnowledgeCheckDraft retired, KnowledgeCheckDraft d) {
                return write(d.ownerId(), d.source(), () -> delegate.replace(old, retired, d));
            }
            public boolean delete(KnowledgeCheckDraft d) { return write(d.ownerId(), d.source(), () -> delegate.delete(d)); }
        };
    }
}
