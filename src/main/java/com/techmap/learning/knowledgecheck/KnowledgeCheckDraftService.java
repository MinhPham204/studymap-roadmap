package com.techmap.learning.knowledgecheck;

import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraft.*;

import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.EnumMap;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Private draft domain orchestration. Runtime adapters are wired separately; unit tests supply
 * isolated sources/generators/stores and never use a DB. D02 is confirmed.
 */
public final class KnowledgeCheckDraftService {
    public interface SourcePort {
        /** Must resolve the exact Draft revision/Published version and trusted current owner. */
        SourceSnapshot loadForEditing(Actor actor, SourceRef requested);
    }
    @FunctionalInterface
    public interface GenerationPort {
        List<Item> generate(SourceSnapshot source, Set<Type> types, Difficulty difficulty);
        default List<Item> generate(SourceSnapshot source, Set<Type> types, Difficulty difficulty, Map<Type, Integer> counts) {
            return generate(source, types, difficulty);
        }
    }
    public interface DraftStore {
        Optional<KnowledgeCheckDraft> find(String id);
        boolean insert(KnowledgeCheckDraft draft);
        boolean update(KnowledgeCheckDraft expected, KnowledgeCheckDraft updated);
        /** Atomically compare expected, retain it as superseded, and insert next or change nothing. */
        boolean replace(KnowledgeCheckDraft expected, KnowledgeCheckDraft superseded, KnowledgeCheckDraft next);
        boolean delete(KnowledgeCheckDraft expected);
    }
    public enum Reason {
        INVALID_REQUEST, FORBIDDEN, NOT_FOUND, SOURCE_EMPTY, SOURCE_CHANGED,
        SOURCE_UNAVAILABLE, INVALID_CONTENT, INVALID_AI_RESPONSE, AI_TIMEOUT, AI_UNAVAILABLE,
        INSUFFICIENT_CREDITS,
        GENERATION_FAILED, STORE_FAILED, CONFLICT, DRAFT_REPLACED, APPROVAL_REQUIRED, SHORT_ANSWER_POLICY_PENDING
    }
    public static final class DraftException extends RuntimeException {
        private final Reason reason;
        public DraftException(Reason reason) { super(reason.name()); this.reason = reason; }
        public Reason reason() { return reason; }
    }

    private final SourcePort sources;
    private final GenerationPort generation;
    private final DraftStore store;
    private final Clock clock;
    private final Supplier<String> ids;

    public KnowledgeCheckDraftService(SourcePort sources, GenerationPort generation, DraftStore store) {
        this(sources, generation, store, Clock.systemUTC(), () -> UUID.randomUUID().toString());
    }

    public KnowledgeCheckDraftService(SourcePort sources, GenerationPort generation, DraftStore store,
                                     Clock clock, Supplier<String> ids) {
        this.sources = sources; this.generation = generation; this.store = store;
        this.clock = clock; this.ids = ids;
    }

    public KnowledgeCheckDraft generate(Actor actor, SourceRef ref, Set<Type> types, Difficulty difficulty) {
        return generate(actor, ref, types, difficulty, null);
    }

    public KnowledgeCheckDraft generate(Actor actor, SourceRef ref, Set<Type> types, Difficulty difficulty, Map<Type, Object> counts) {
        KnowledgeCheckDraft draft = generated(actor, ref, types, difficulty, counts);
        write(() -> store.insert(draft));
        return draft;
    }

    /** Generates quiz questions for the shared quiz editor without persisting a private AI draft. */
    public KnowledgeCheckDraft generateQuizPreview(Actor actor, SourceRef ref, Set<Type> types,
                                                   Difficulty difficulty, Map<Type, Object> counts) {
        if (types == null || types.isEmpty() || types.contains(Type.FLASHCARD)) throw failure(Reason.INVALID_REQUEST);
        return generated(actor, ref, types, difficulty, counts);
    }

    /** Generates Flashcards for the shared set editor without persisting a private AI draft. */
    public KnowledgeCheckDraft generateFlashcardPreview(Actor actor, SourceRef ref, Set<Type> types,
                                                        Difficulty difficulty, Map<Type, Object> counts) {
        if (types == null || !types.equals(Set.of(Type.FLASHCARD))) throw failure(Reason.INVALID_REQUEST);
        return generated(actor, ref, types, difficulty, counts);
    }

    /** Replaces an active draft, including a stale Draft after selecting its current source revision. */
    public KnowledgeCheckDraft regenerate(Actor actor, String id, SourceRef ref, Set<Type> types, Difficulty difficulty) {
        return regenerate(actor, id, ref, types, difficulty, null);
    }

    public KnowledgeCheckDraft regenerate(Actor actor, String id, SourceRef ref, Set<Type> types, Difficulty difficulty, Map<Type, Object> counts) {
        KnowledgeCheckDraft existing = ownedRecord(actor, id);
        validateSource(ref);
        SourceRef previous = existing.source();
        if (!previous.roadmapId().equals(ref.roadmapId()) || !previous.nodeId().equals(ref.nodeId())
                || previous.kind() != ref.kind() || !Objects.equals(previous.versionId(), ref.versionId())) {
            throw failure(Reason.INVALID_REQUEST);
        }
        KnowledgeCheckDraft next = generated(actor, ref, types, difficulty, counts);
        if (existing.id().equals(next.id())) throw failure(Reason.CONFLICT);
        write(() -> store.replace(existing, existing.supersededBy(next.id(), clock.instant()), next));
        return next;
    }

    private KnowledgeCheckDraft generated(Actor actor, SourceRef ref, Set<Type> types, Difficulty difficulty, Map<Type, Object> counts) {
        requireTeacher(actor);
        validateSource(ref);
        if (types == null || types.isEmpty() || types.stream().anyMatch(Objects::isNull) || difficulty == null) {
            throw failure(Reason.INVALID_REQUEST);
        }
        Set<Type> requested = Set.copyOf(types);
        Map<Type, Integer> requestedCounts = checkedCounts(requested, counts);
        SourceSnapshot source = loadOwnedSource(actor, ref);
        if (blank(source.plainText())) throw failure(Reason.SOURCE_EMPTY);
        List<Item> items;
        try { items = generation.generate(source, requested, difficulty, requestedCounts); }
        catch (DraftException e) { throw e; }
        catch (RuntimeException e) { throw failure(Reason.GENERATION_FAILED); }
        items = validateItems(items, false);
        Set<Type> actual = new HashSet<>();
        items.forEach(item -> actual.add(item.type()));
        if (!actual.equals(requested)) throw failure(Reason.INVALID_CONTENT);
        if (items.size() != requestedCounts.values().stream().mapToInt(Integer::intValue).sum()
                || !matchesCounts(items, requestedCounts)) throw failure(Reason.INVALID_AI_RESPONSE);
        ensureCurrent(actor, ref);
        var now = clock.instant();
        String id = ids.get();
        if (blank(id)) throw failure(Reason.INVALID_REQUEST);
        return new KnowledgeCheckDraft(id, actor.userId(), ref, items, now, now);
    }

    private static Map<Type, Integer> checkedCounts(Set<Type> types, Map<Type, Object> raw) {
        Map<Type, Integer> counts = new EnumMap<>(Type.class);
        if (raw == null) types.forEach(type -> counts.put(type, 1));
        else {
            if (!raw.keySet().equals(types)) throw failure(Reason.INVALID_REQUEST);
            for (var entry : raw.entrySet()) {
                Object value = entry.getValue();
                if (!(value instanceof Integer number) || number < 1 || number > 10) throw failure(Reason.INVALID_REQUEST);
                counts.put(entry.getKey(), number);
            }
        }
        if (counts.values().stream().mapToInt(Integer::intValue).sum() > 10) throw failure(Reason.INVALID_REQUEST);
        return Map.copyOf(counts);
    }

    private static boolean matchesCounts(List<Item> items, Map<Type, Integer> counts) {
        return counts.entrySet().stream().allMatch(entry ->
                items.stream().filter(item -> item.type() == entry.getKey()).count() == entry.getValue());
    }

    public KnowledgeCheckDraft read(Actor actor, String id) { return owned(actor, id); }

    public KnowledgeCheckDraft update(Actor actor, String id, List<Item> items) {
        KnowledgeCheckDraft existing = owned(actor, id);
        List<Item> checked = validateItems(items, true);
        ensureCurrent(actor, existing.source());
        KnowledgeCheckDraft updated = new KnowledgeCheckDraft(existing.id(), existing.ownerId(), existing.source(),
                checked, existing.createdAt(), clock.instant(), existing.editRevision() + 1, Status.ACTIVE, null);
        write(() -> store.update(existing, updated));
        return updated;
    }

    public void delete(Actor actor, String id) {
        KnowledgeCheckDraft existing = owned(actor, id);
        write(() -> store.delete(existing));
    }

    private KnowledgeCheckDraft owned(Actor actor, String id) {
        KnowledgeCheckDraft draft = ownedRecord(actor, id);
        ensureCurrent(actor, draft.source());
        return draft;
    }

    private KnowledgeCheckDraft ownedRecord(Actor actor, String id) {
        requireTeacher(actor);
        if (blank(id)) throw failure(Reason.INVALID_REQUEST);
        KnowledgeCheckDraft draft;
        try { draft = store.find(id).orElseThrow(() -> failure(Reason.NOT_FOUND)); }
        catch (DraftException e) { throw e; }
        catch (RuntimeException e) { throw failure(Reason.STORE_FAILED); }
        if (!actor.userId().equals(draft.ownerId())) throw failure(Reason.FORBIDDEN);
        if (draft.status() != Status.ACTIVE) throw failure(Reason.DRAFT_REPLACED);
        return draft;
    }

    private void ensureCurrent(Actor actor, SourceRef ref) {
        loadOwnedSource(actor, ref);
    }

    private SourceSnapshot loadOwnedSource(Actor actor, SourceRef ref) {
        SourceSnapshot source;
        try {
            source = sources.loadForEditing(actor, ref);
        } catch (DraftException e) { throw e; }
        catch (RuntimeException e) { throw failure(Reason.SOURCE_UNAVAILABLE); }
        if (source == null || !ref.equals(source.ref())) throw failure(Reason.SOURCE_CHANGED);
        if (!actor.userId().equals(source.roadmapOwnerId())) throw failure(Reason.FORBIDDEN);
        return source;
    }

    private void write(Supplier<Boolean> operation) {
        boolean committed;
        try { committed = Boolean.TRUE.equals(operation.get()); }
        catch (DraftException e) { throw e; }
        catch (RuntimeException e) { throw failure(Reason.STORE_FAILED); }
        if (!committed) throw failure(Reason.CONFLICT);
    }

    private static void requireTeacher(Actor actor) {
        if (actor == null || blank(actor.userId()) || !actor.teacher()) throw failure(Reason.FORBIDDEN);
    }

    private static void validateSource(SourceRef source) {
        if (source == null || blank(source.roadmapId()) || blank(source.nodeId()) || source.kind() == null
                || blank(source.revision()) || (source.kind() == SourceKind.PUBLISHED && blank(source.versionId()))) {
            throw failure(Reason.INVALID_REQUEST);
        }
    }

    static List<Item> validateItems(List<Item> items, boolean allowEmpty) {
        if (items == null || (!allowEmpty && items.isEmpty())) throw failure(Reason.INVALID_CONTENT);
        Set<String> itemIds = new HashSet<>();
        for (Item item : items) {
            if (item == null || blank(item.id()) || !itemIds.add(item.id()) || item.type() == null
                    || blank(item.prompt()) || blank(item.answer()) || blank(item.explanation())) throw failure(Reason.INVALID_CONTENT);
            boolean choice = item.type() == Type.MULTIPLE_CHOICE || item.type() == Type.TRUE_FALSE;
            if (!choice && !item.options().isEmpty()) throw failure(Reason.INVALID_CONTENT);
            if (choice) {
                if (item.options().size() < 2 || item.options().size() > 6
                        || (item.type() == Type.TRUE_FALSE && item.options().size() != 2)) throw failure(Reason.INVALID_CONTENT);
                int correct = 0;
                Set<String> optionIds = new HashSet<>();
                for (Option option : item.options()) {
                    if (option == null || blank(option.id()) || blank(option.text())
                            || !option.id().equals(option.id().strip()) || !optionIds.add(option.id())) throw failure(Reason.INVALID_CONTENT);
                    if (option.correct()) {
                        correct++;
                        if (!option.id().equals(item.answer())) throw failure(Reason.INVALID_CONTENT);
                    }
                }
                if (correct != 1) throw failure(Reason.INVALID_CONTENT);
            }
        }
        return List.copyOf(items);
    }

    private static boolean blank(String text) { return text == null || text.replace('\u00a0', ' ').isBlank(); }
    private static DraftException failure(Reason reason) { return new DraftException(reason); }
}
