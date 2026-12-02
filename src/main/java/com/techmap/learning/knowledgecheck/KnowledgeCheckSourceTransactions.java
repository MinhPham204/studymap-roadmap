package com.techmap.learning.knowledgecheck;
import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraft.*;
import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraftService.*;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.mongodb.MongoException;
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
            var updated = mongo.updateFirst(Query.query(criteria), new Update().inc("knowledgeCheckFence", 1L), RoadMap.class);
            if (updated.getMatchedCount() != 1) throw new DraftException(Reason.SOURCE_CHANGED);
            if (source.kind() == SourceKind.DRAFT) fenceDraft(source);
            T result = work.get();
            if (Boolean.FALSE.equals(result)) status.setRollbackOnly();
            return result;
        });
    }
    private void fenceDraft(SourceRef source) {
        var draft = mongo.findById(source.roadmapId(), RoadmapDraft.class);
        var node = draft == null ? null : StoredNodeKnowledgeCheckSource.findNode(draft, source.nodeId());
        if (node == null || !StoredNodeKnowledgeCheckSource.draftRevision(node.getContent()).equals(source.revision())) {
            throw new DraftException(Reason.SOURCE_CHANGED);
        }

        var sameNode = Criteria.where("nodeId").is(source.nodeId()).and("content").is(node.getContent());
        var draftQuery = Query.query(Criteria.where("_id").is(source.roadmapId()).and("nodes").elemMatch(sameNode));
        try {
            var updated = mongo.updateFirst(draftQuery, new Update().inc("knowledgeCheckFence", 1L), RoadmapDraft.class);
            if (updated.getMatchedCount() != 1) throw new DraftException(Reason.SOURCE_CHANGED);
        } catch (org.springframework.dao.DataAccessException failure) {
            if (failure.getMostSpecificCause() instanceof MongoException mongoFailure && mongoFailure.getCode() == 112) {
                throw new DraftException(Reason.SOURCE_CHANGED);
            }
            throw failure;
        }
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
