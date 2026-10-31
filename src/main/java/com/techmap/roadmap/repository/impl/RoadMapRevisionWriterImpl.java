package com.techmap.roadmap.repository.impl;
import com.techmap.roadmap.entity.RoadMap;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.beans.factory.annotation.Autowired;
import com.techmap.roadmap.embedding.EmbeddingSourceOutbox;

/** Fragment overrides MongoRepository.save; legacy null revisions match missing fields without migration. */
public class RoadMapRevisionWriterImpl implements RoadMapRevisionWriter<RoadMap> {
    private final MongoTemplate mongo;
    private final EmbeddingSourceOutbox outbox;
    public RoadMapRevisionWriterImpl(MongoTemplate mongo) { this.mongo = mongo; this.outbox = null; }
    @Autowired
    public RoadMapRevisionWriterImpl(MongoTemplate mongo, EmbeddingSourceOutbox outbox) { this.mongo = mongo; this.outbox = outbox; }
    public <S extends RoadMap> java.util.List<S> saveAll(Iterable<S> entities) {
        var saved = new java.util.ArrayList<S>();
        for (S entity : entities) saved.add(save(entity));
        return saved; // same per-document semantics, not a batch transaction
    }
    public <S extends RoadMap> S save(S entity) {
        String originalId = entity.getId();
        Long expected = entity.getSourceRevision();
        try {
            java.util.function.Supplier<S> operation = () -> {
                if (originalId == null) {
                    entity.setSourceRevision(0L);
                    return mongo.insert(entity);
                }
                entity.setSourceRevision(expected == null ? 1L : Math.addExact(expected, 1L));
                var query = Query.query(Criteria.where("_id").is(originalId).and("sourceRevision").is(expected));
                S saved = mongo.findAndReplace(query, entity, FindAndReplaceOptions.options().returnNew());
                if (saved == null) throw new OptimisticLockingFailureException("Roadmap changed; reload before saving");
                return saved;
            };
            return outbox == null ? operation.get() : outbox.write(operation);
        } catch (RuntimeException failure) {
            entity.setSourceRevision(expected);
            if (originalId == null) entity.setId(null);
            throw failure;
        }
    }
}
