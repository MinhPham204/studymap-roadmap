package com.techmap.learning.knowledgecheck;

import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraftService.*;

import com.techmap.learning.knowledgecheck.KnowledgeCheckEntityMapper.StoredDraft;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

/** One private family document makes retaining old + inserting successor a single atomic replacement.
 * Never stored in Quiz/Question/FlashcardSet collections. BSON size errors leave the old document intact.
 */
@Repository
public class MongoKnowledgeCheckDraftStore implements DraftStore {
    @Document("KnowledgeCheckDraftFamily")
    public record Family(@Id String id, long revision, List<StoredDraft> records) {}
    private final MongoTemplate mongo;
    public MongoKnowledgeCheckDraftStore(MongoTemplate mongo) { this.mongo = mongo; }

    private Family family(String id) {
        return mongo.findOne(Query.query(Criteria.where("records.draft.id").is(id)), Family.class);
    }

    public Optional<KnowledgeCheckDraft> find(String id) {
        Family family = family(id);
        return family == null ? Optional.empty() : family.records().stream().map(StoredDraft::draft)
                .filter(d -> id.equals(d.id())).findFirst();
    }

    public Optional<KnowledgeCheckDraft> latest(String owner, KnowledgeCheckDraft.SourceRef source) {
        return list(owner, source).stream().findFirst();
    }

    public List<KnowledgeCheckDraft> list(String owner, KnowledgeCheckDraft.SourceRef source) {
        var families = mongo.find(Query.query(Criteria.where("records.draft.ownerId").is(owner)
                .and("records.draft.source.roadmapId").is(source.roadmapId())
                .and("records.draft.source.nodeId").is(source.nodeId())), Family.class);
        return families.stream().flatMap(f -> f.records().stream()).map(StoredDraft::draft)
                .filter(d -> d.ownerId().equals(owner) && d.source().equals(source)
                        && d.status() == KnowledgeCheckDraft.Status.ACTIVE)
                .sorted(Comparator.comparing(KnowledgeCheckDraft::createdAt).reversed()
                        .thenComparing(KnowledgeCheckDraft::id)).toList();
    }

    public boolean insert(KnowledgeCheckDraft draft) {
        try {
            mongo.insert(new Family(draft.id(), 0, List.of(KnowledgeCheckEntityMapper.map(draft)))); return true;
        } catch (DuplicateKeyException conflict) { return false; }
    }

    public boolean update(KnowledgeCheckDraft expected, KnowledgeCheckDraft updated) {
        return commit(expected, List.of(KnowledgeCheckEntityMapper.map(updated)));
    }
    public boolean replace(KnowledgeCheckDraft expected, KnowledgeCheckDraft superseded, KnowledgeCheckDraft next) {
        return commit(expected, List.of(KnowledgeCheckEntityMapper.map(superseded), KnowledgeCheckEntityMapper.map(next)));
    }
    public boolean delete(KnowledgeCheckDraft expected) { return commit(expected, List.of()); }

    private boolean commit(KnowledgeCheckDraft expected, List<StoredDraft> replacement) {
        Family family = family(expected.id());
        if (family == null || family.records().stream().noneMatch(r -> r.draft().equals(expected))) return false;
        var records = new ArrayList<>(family.records());
        records.removeIf(r -> r.draft().id().equals(expected.id()));
        if (replacement.stream().anyMatch(n -> records.stream().anyMatch(r -> r.draft().id().equals(n.draft().id())))) return false;
        records.addAll(replacement);
        var query = Query.query(Criteria.where("_id").is(family.id()).and("revision").is(family.revision()));
        return mongo.findAndReplace(query, new Family(family.id(), family.revision() + 1, List.copyOf(records)),
                FindAndReplaceOptions.options().returnNew()) != null;
    }
}
