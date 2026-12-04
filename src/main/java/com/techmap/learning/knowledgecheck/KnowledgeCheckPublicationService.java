package com.techmap.learning.knowledgecheck;

import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraft.*;
import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraftService.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

/** Review and publication are explicit. No provider calls; all learner writes share the source transaction. */
@Service
public class KnowledgeCheckPublicationService {
    @Document("KnowledgeCheckApproval")
    public record Approval(@Id String id, KnowledgeCheckDraft snapshot, Instant reviewedAt) {}
    public record Settings(String title, Integer durationMinutes, Integer maxAttempts,
                           Boolean quizRequired, Boolean flashcardRequired) {}
    @Document("KnowledgeCheckPublication")
    public record Publication(@Id String id, String ownerId, String draftId, long editRevision,
                              SourceRef source, KnowledgeCheckDraft snapshot, Instant reviewedAt,
                              Instant publishedAt, Settings settings, String quizId, String flashcardSetId) {}
    private final KnowledgeCheckDraftService drafts;
    private final StoredNodeKnowledgeCheckSource sources;
    private final KnowledgeCheckSourceTransactions transactions;
    private final MongoTemplate mongo;
    public KnowledgeCheckPublicationService(KnowledgeCheckDraftService drafts, StoredNodeKnowledgeCheckSource sources,
            KnowledgeCheckSourceTransactions transactions, MongoTemplate mongo) {
        this.drafts = drafts; this.sources = sources; this.transactions = transactions; this.mongo = mongo;
    }
    private static String key(String id, long revision) {
        return UUID.nameUUIDFromBytes(("ai-publication:" + id + ":" + revision).getBytes(StandardCharsets.UTF_8)).toString();
    }
    private KnowledgeCheckDraft checked(Actor actor, String id, long revision) {
        var draft = drafts.read(actor, id); // current owner, ACTIVE record and exact current source
        if (revision < 0 || draft.editRevision() != revision) throw new DraftException(Reason.CONFLICT);
        validateItems(draft.items(), false);
        return draft;
    }
    public Approval approve(Actor actor, String id, long revision) {
        var draft = checked(actor, id, revision);
        return transactions.write(actor.userId(), draft.source(), () -> {
            var current = checked(actor, id, revision);
            String approvalId = key(id, revision);
            var existing = mongo.findById(approvalId, Approval.class);
            if (existing != null) {
                if (!existing.snapshot().equals(current)) throw new DraftException(Reason.CONFLICT);
                return existing;
            }
            return mongo.insert(new Approval(approvalId, current, Instant.now()));
        });
    }
    public Publication publish(Actor actor, String id, long revision, Settings settings) {
        if (!actor.teacher()) throw new DraftException(Reason.FORBIDDEN);
        var receipt = mongo.findById(key(id, revision), Publication.class);
        if (receipt != null) {
            if (!actor.userId().equals(receipt.ownerId())) throw new DraftException(Reason.FORBIDDEN);
            sources.current(actor, receipt.source().roadmapId(), receipt.source().nodeId());
            if (!samePublicationSettings(receipt.settings(), settings)) throw new DraftException(Reason.CONFLICT);
            return receipt;
        }
        Settings unlimitedSettings = settings == null ? null : new Settings(settings.title(), settings.durationMinutes(),
                null, settings.quizRequired(), settings.flashcardRequired());
        var draft = checked(actor, id, revision);
        validateSettings(draft, unlimitedSettings);
        return transactions.write(actor.userId(), draft.source(), () -> {
            var current = checked(actor, id, revision);
            String publicationId = key(id, revision);
            var previous = mongo.findById(publicationId, Publication.class);
            if (previous != null) {
                if (!actor.userId().equals(previous.ownerId()) || !samePublicationSettings(previous.settings(), unlimitedSettings)) throw new DraftException(Reason.CONFLICT);
                return previous;
            }
            var approval = mongo.findById(publicationId, Approval.class);
            if (approval == null || !approval.snapshot().equals(current)) throw new DraftException(Reason.APPROVAL_REQUIRED);
            var mapped = KnowledgeCheckEntityMapper.map(current);
            var time = Instant.now();
            var date = LocalDateTime.ofInstant(time, ZoneOffset.UTC);
            String quizId = null; String cardsId = null;
            if (mapped.quiz() != null) {
                var quiz = mapped.quiz(); quizId = publicationId + ":quiz";
                quiz.setId(quizId); quiz.setTitle(unlimitedSettings.title()); quiz.setVisible(true);
                quiz.setDurationMinutes(unlimitedSettings.durationMinutes()); quiz.setMaxAttempts(null);
                quiz.setKnowledgeCheckPublicationId(publicationId); quiz.setKnowledgeCheckRequired(unlimitedSettings.quizRequired());
                quiz.setCreatedAt(date); quiz.setUpdatedAt(date); quiz.setDeleted(false);
                int index = 0;
                for (var question : quiz.getQuestions()) {
                    String newId = quizId + ":q:" + (++index);
                    question.setId(newId); question.setQuizId(quizId); question.setCreatedAt(date); question.setUpdatedAt(date); question.setDeleted(false);
                    int optionIndex = 0;
                    for (var option : question.getOptions()) {
                        String newOptionId = newId + ":o:" + (++optionIndex);
                        option.setId(newOptionId); option.setQuestionId(newId); option.setDeleted(false);
                        if (Boolean.TRUE.equals(option.getIsCorrect())) question.setCorrectAnswer(newOptionId);
                    }
                }
                mongo.insert(quiz);
                for (var question : quiz.getQuestions()) mongo.insert(question);
            }
            if (mapped.flashcards() != null) {
                var cards = mapped.flashcards(); cardsId = publicationId + ":cards";
                cards.setId(cardsId); cards.setTitle(unlimitedSettings.title()); cards.setVisible(true);
                cards.setKnowledgeCheckPublicationId(publicationId); cards.setKnowledgeCheckRequired(unlimitedSettings.flashcardRequired());
                cards.setCreatedAt(date); cards.setUpdatedAt(date); cards.setDeleted(false);
                int index = 0;
                for (var card : cards.getCards()) card.setId(cardsId + ":card:" + (++index));
                mongo.insert(cards);
            }
            return mongo.insert(new Publication(publicationId, actor.userId(), id, revision, current.source(), current,
                    approval.reviewedAt(), time, unlimitedSettings, quizId, cardsId));
        });
    }
    public List<Publication> list(Actor actor, String roadmapId, String nodeId) {
        return list(actor, roadmapId, nodeId, null);
    }
    /**
     * Read-only list of this owner's publications for a node, newest first. A blank {@code versionId} keeps the
     * original behaviour; otherwise only publications generated from exactly that Published version are returned.
     * Draft-sourced publications carry no version id, so they never match a version filter. An unknown version, or a
     * node that is not in that version, fails like {@code /source} does (not found).
     */
    public List<Publication> list(Actor actor, String roadmapId, String nodeId, String versionId) {
        boolean byVersion = versionId != null && !versionId.isBlank();
        // validates roadmap ownership (and, for a version filter, that the version holds the node) without trusting browser owner
        if (byVersion) sources.current(actor, roadmapId, nodeId, versionId); else sources.current(actor, roadmapId, nodeId);
        var criteria = Criteria.where("ownerId").is(actor.userId())
                .and("source.roadmapId").is(roadmapId).and("source.nodeId").is(nodeId);
        if (byVersion) criteria = criteria.and("source.versionId").is(versionId);
        return mongo.find(Query.query(criteria)
                .with(org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "publishedAt")), Publication.class);
    }
    private static void validateSettings(KnowledgeCheckDraft draft, Settings s) {
        if (s == null || s.title() == null || s.title().isBlank() || s.title().length() > 200
                || (s.durationMinutes() != null && s.durationMinutes() < 1)
                || (s.maxAttempts() != null && s.maxAttempts() < 1)
                || (draft.quiz().isPresent() && s.quizRequired() == null)
                || (draft.flashcards().isPresent() && s.flashcardRequired() == null)) throw new DraftException(Reason.INVALID_REQUEST);
    }
    private static boolean samePublicationSettings(Settings saved, Settings requested) {
        if (saved == null) return requested == null;
        if (saved.equals(requested)) return true;
        // A request with no attempt limit can replay a publication made by the legacy UI with a finite limit.
        return requested != null && requested.maxAttempts() == null
                && java.util.Objects.equals(saved.title(), requested.title())
                && java.util.Objects.equals(saved.durationMinutes(), requested.durationMinutes())
                && java.util.Objects.equals(saved.quizRequired(), requested.quizRequired())
                && java.util.Objects.equals(saved.flashcardRequired(), requested.flashcardRequired());
    }
}
