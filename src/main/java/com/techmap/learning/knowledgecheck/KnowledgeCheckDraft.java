package com.techmap.learning.knowledgecheck;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Private draft model. Mongo adapters embed it in draft families, never in learner collections. */
public record KnowledgeCheckDraft(String id, String ownerId, SourceRef source, List<Item> items,
                                 Instant createdAt, Instant updatedAt, long editRevision,
                                 Status status, String replacedBy) {
    public KnowledgeCheckDraft { items = List.copyOf(items); }

    public KnowledgeCheckDraft(String id, String ownerId, SourceRef source, List<Item> items,
                               Instant createdAt, Instant updatedAt) {
        this(id, ownerId, source, items, createdAt, updatedAt, 0, Status.ACTIVE, null);
    }

    /** Preview projections, not persisted Quiz/FlashcardSet entities or an agreed CT-02 DTO. */
    public Optional<QuizPart> quiz() {
        var questions = items.stream().filter(item -> item.type() != Type.FLASHCARD).toList();
        return questions.isEmpty() ? Optional.empty() : Optional.of(new QuizPart(id, source, questions, null));
    }

    public Optional<FlashcardPart> flashcards() {
        var cards = items.stream().filter(item -> item.type() == Type.FLASHCARD).toList();
        return cards.isEmpty() ? Optional.empty() : Optional.of(new FlashcardPart(id, source, cards, null));
    }

    public KnowledgeCheckDraft supersededBy(String nextId, Instant now) {
        return new KnowledgeCheckDraft(id, ownerId, source, items, createdAt, now,
                editRevision + 1, Status.SUPERSEDED, nextId);
    }

    public enum Status { ACTIVE, SUPERSEDED }
    public record QuizPart(String generationId, SourceRef source, List<Item> questions, Boolean requiredDefault) {
        public QuizPart { questions = List.copyOf(questions); }
    }
    public record FlashcardPart(String generationId, SourceRef source, List<Item> cards, Boolean requiredDefault) {
        public FlashcardPart { cards = List.copyOf(cards); }
    }

    public enum Type { MULTIPLE_CHOICE, TRUE_FALSE, SHORT_ANSWER, FLASHCARD }
    public enum Difficulty { EASY, MEDIUM, HARD }
    public enum SourceKind { DRAFT, PUBLISHED }
    /** Actor must be constructed by an authenticated server boundary, never from a request DTO. */
    public record Actor(String userId, boolean teacher) {}
    public record SourceRef(String roadmapId, String nodeId, SourceKind kind, String revision, String versionId) {}
    /** Owner comes from the trusted source adapter, never from the UI or provider. */
    public record SourceSnapshot(SourceRef ref, String plainText, String roadmapOwnerId) {}
    public record Option(String id, String text, boolean correct) {}
    public record Item(String id, Type type, String prompt, String answer, String explanation, List<Option> options) {
        public Item { options = options == null ? List.of() : List.copyOf(options); }
    }
}
