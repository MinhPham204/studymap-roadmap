package com.techmap.learning.knowledgecheck;

import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraft.*;
import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraftService.*;
import static org.assertj.core.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import org.junit.jupiter.api.Test;

class KnowledgeCheckDraftServiceTest {
    private final Actor owner = new Actor("teacher-a", true);
    private final SourceRef source = new SourceRef("roadmap", "node", SourceKind.DRAFT, "r7", null);
    private final FakeSource sources = new FakeSource();
    private final MemoryStore store = new MemoryStore();
    private int calls;
    private int sequence;
    private final Clock clock = Clock.fixed(Instant.parse("2026-10-22T03:00:00Z"), ZoneOffset.UTC);

    private KnowledgeCheckDraftService service() {
        return service((snapshot, types, difficulty) -> { calls++; return types.stream().map(this::item).toList(); });
    }
    private KnowledgeCheckDraftService service(GenerationPort generator) {
        return new KnowledgeCheckDraftService(sources, generator, store, clock, () -> "draft-" + ++sequence);
    }
    private Item item(Type type) {
        boolean choice = type == Type.MULTIPLE_CHOICE || type == Type.TRUE_FALSE;
        return new Item(type.name(), type, "Question", choice ? "a" : "Answer", "From the lesson",
                choice ? List.of(new Option("a", "Yes", true), new Option("b", "No", false)) : List.of());
    }
    private KnowledgeCheckDraft create(KnowledgeCheckDraftService service) {
        return service.generate(owner, source, EnumSet.allOf(Type.class), Difficulty.MEDIUM);
    }

    @Test
    void ownerCanGenerateEditReloadRemoveItemsAndDeletePrivateDraft() {
        var service = service();
        var created = create(service);
        assertThat(created.ownerId()).isEqualTo(owner.userId());
        assertThat(created.source()).isEqualTo(source);
        assertThat(created.items()).hasSize(4);
        Item edited = new Item("edited", Type.SHORT_ANSWER, "New question", "New answer", "Explanation", List.of());
        var updated = service.update(owner, created.id(), List.of(edited));
        assertThat(updated.createdAt()).isEqualTo(created.createdAt());
        assertThat(service.read(owner, created.id()).items()).containsExactly(edited);
        service.update(owner, created.id(), List.of());
        assertThat(service.read(owner, created.id()).items()).isEmpty();
        service.delete(owner, created.id());
        assertReason(() -> service.read(owner, created.id()), Reason.NOT_FOUND);
    }

    @Test
    void learnerCannotGenerateOrReadAndOtherTeacherCannotReadEditDeleteById() {
        var service = service();
        var created = create(service);
        var learner = new Actor("student", false);
        assertReason(() -> service.generate(learner, source, Set.of(Type.SHORT_ANSWER), Difficulty.EASY), Reason.FORBIDDEN);
        assertReason(() -> service.read(learner, created.id()), Reason.FORBIDDEN);
        var other = new Actor("teacher-b", true);
        assertReason(() -> service.read(other, created.id()), Reason.FORBIDDEN);
        assertReason(() -> service.update(other, created.id(), List.of()), Reason.FORBIDDEN);
        assertReason(() -> service.delete(other, created.id()), Reason.FORBIDDEN);
        assertThat(store.data).hasSize(1);
    }

    @Test
    void sourcePermissionIsRequiredBeforeGeneratorAndAgainAfterIt() {
        sources.denied = true;
        assertReason(() -> create(service()), Reason.FORBIDDEN);
        assertThat(calls).isZero();
        sources.denied = false;
        var service = service((s, types, difficulty) -> {
            sources.current = false;
            return types.stream().map(this::item).toList();
        });
        assertReason(() -> create(service), Reason.SOURCE_CHANGED);
        assertThat(store.data).isEmpty();
    }

    @Test
    void emptyOrMismatchedSourceNeverCallsGenerator() {
        sources.text = " \u00a0 ";
        assertReason(() -> create(service()), Reason.SOURCE_EMPTY);
        sources.text = "Lesson";
        sources.ref = new SourceRef("other-roadmap", "node", SourceKind.DRAFT, "r7", null);
        assertReason(() -> create(service()), Reason.SOURCE_CHANGED);
        assertThat(calls).isZero();
    }

    @Test
    void rejectsPublishedSourceWithoutVersion() {
        var ref = new SourceRef("roadmap", "node", SourceKind.PUBLISHED, "r7", null);
        assertReason(() -> service().generate(owner, ref, Set.of(Type.SHORT_ANSWER), Difficulty.EASY), Reason.INVALID_REQUEST);
        assertThat(calls).isZero();
    }

    @Test
    void generationFailureAndInvalidTypesNeverPersist() {
        assertReason(() -> create(service((s, t, d) -> { throw new RuntimeException("private provider message"); })), Reason.GENERATION_FAILED);
        assertReason(() -> create(service((s, t, d) -> List.of(item(Type.SHORT_ANSWER)))), Reason.INVALID_CONTENT);
        assertThat(store.data).isEmpty();
    }

    @Test
    void quizPreviewValidatesAndReturnsQuestionsWithoutPersistingDraft() {
        var preview = service().generateQuizPreview(owner, source,
                Set.of(Type.MULTIPLE_CHOICE, Type.SHORT_ANSWER), Difficulty.MEDIUM, null);

        assertThat(preview.ownerId()).isEqualTo(owner.userId());
        assertThat(preview.source()).isEqualTo(source);
        assertThat(preview.items()).extracting(Item::type).containsExactlyInAnyOrder(Type.MULTIPLE_CHOICE, Type.SHORT_ANSWER);
        assertThat(store.data).isEmpty();

        assertReason(() -> service().generateQuizPreview(owner, source, Set.of(Type.FLASHCARD), Difficulty.EASY, null),
                Reason.INVALID_REQUEST);
        assertThat(store.data).isEmpty();
    }

    @Test
    void quizPreviewStillChecksSourceAndOwnerBeforeAndAfterGeneration() {
        sources.denied = true;
        assertReason(() -> service().generateQuizPreview(owner, source, Set.of(Type.SHORT_ANSWER), Difficulty.EASY, null),
                Reason.FORBIDDEN);
        assertThat(calls).isZero();

        sources.denied = false;
        var service = service((s, types, difficulty) -> {
            sources.current = false;
            return types.stream().map(this::item).toList();
        });
        assertReason(() -> service.generateQuizPreview(owner, source, Set.of(Type.SHORT_ANSWER), Difficulty.EASY, null),
                Reason.SOURCE_CHANGED);
        assertThat(store.data).isEmpty();
    }

    @Test
    void preservesSafeTypedTimeoutFromTheGeneratorAdapter() {
        assertReason(() -> create(service((s, t, d) -> { throw new DraftException(Reason.AI_TIMEOUT); })), Reason.AI_TIMEOUT);
        assertThat(store.data).isEmpty();
    }

    @Test
    void invalidEditDoesNotMutateSavedContent() {
        var service = service();
        var draft = create(service);
        var bad = new Item("bad", Type.TRUE_FALSE, "Q", "b", "Why",
                List.of(new Option("a", "Yes", true), new Option("b", "No", false)));
        assertReason(() -> service.update(owner, draft.id(), List.of(bad)), Reason.INVALID_CONTENT);
        assertThat(service.read(owner, draft.id())).isEqualTo(draft);
    }

    @Test
    void lostSourcePermissionPreventsReadUpdateAndDelete() {
        var service = service();
        var draft = create(service);
        sources.current = false;
        assertReason(() -> service.read(owner, draft.id()), Reason.SOURCE_CHANGED);
        assertReason(() -> service.update(owner, draft.id(), List.of()), Reason.SOURCE_CHANGED);
        assertReason(() -> service.delete(owner, draft.id()), Reason.SOURCE_CHANGED);
        assertThat(store.data).containsKey(draft.id());
    }

    @Test
    void failedSaveKeepsPreviousSnapshotAndSanitizesError() {
        var service = service();
        var draft = create(service);
        store.fail = true;
        assertReason(() -> service.update(owner, draft.id(), List.of()), Reason.STORE_FAILED);
        store.fail = false;
        assertThat(service.read(owner, draft.id())).isEqualTo(draft);
        assertThatThrownBy(() -> draft.items().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void duplicateItemIdsAreRejected() {
        var service = service();
        var draft = create(service);
        Item same = item(Type.SHORT_ANSWER);
        assertReason(() -> service.update(owner, draft.id(), List.of(same, same)), Reason.INVALID_CONTENT);
        assertThat(service.read(owner, draft.id())).isEqualTo(draft);
    }

    @Test
    void sharedTeacherCannotGenerateEvenWhenSourceAdapterReturnsEditableContent() {
        assertReason(() -> service().generate(new Actor("teacher-b", true), source,
                Set.of(Type.SHORT_ANSWER), Difficulty.EASY), Reason.FORBIDDEN);
        assertThat(calls).isZero();
        assertThat(store.data).isEmpty();
    }

    @Test
    void ownershipIsCheckedAgainAfterGenerationAndOnEveryDraftOperation() {
        var service = service((s, t, d) -> {
            sources.ownerId = "new-owner";
            return t.stream().map(this::item).toList();
        });
        assertReason(() -> create(service), Reason.FORBIDDEN);
        assertThat(store.data).isEmpty();
        sources.ownerId = owner.userId();
        var ordinary = service();
        var draft = create(ordinary);
        sources.ownerId = "new-owner";
        assertReason(() -> ordinary.read(owner, draft.id()), Reason.FORBIDDEN);
        assertReason(() -> ordinary.update(owner, draft.id(), List.of()), Reason.FORBIDDEN);
        assertReason(() -> ordinary.delete(owner, draft.id()), Reason.FORBIDDEN);
    }

    @Test
    void projectsSeparateQuizAndCardsWithSameGenerationSourceAndUnselectedRequirement() {
        var draft = create(service());
        var quiz = draft.quiz().orElseThrow();
        var cards = draft.flashcards().orElseThrow();
        assertThat(quiz.questions()).hasSize(3).noneMatch(i -> i.type() == Type.FLASHCARD);
        assertThat(cards.cards()).hasSize(1).allMatch(i -> i.type() == Type.FLASHCARD);
        assertThat(quiz.generationId()).isEqualTo(draft.id()).isEqualTo(cards.generationId());
        assertThat(quiz.source()).isEqualTo(source).isEqualTo(cards.source());
        assertThat(quiz.requiredDefault()).isNull();
        assertThat(cards.requiredDefault()).isNull();
        assertThatThrownBy(() -> cards.cards().clear()).isInstanceOf(UnsupportedOperationException.class);
        var onlyCards = service().generate(owner, source, Set.of(Type.FLASHCARD), Difficulty.EASY);
        assertThat(onlyCards.quiz()).isEmpty();
        assertThat(onlyCards.flashcards()).isPresent();
    }

    @Test
    void replacesAtomicallyAndRetainsOldPrivateRecordWithoutChangingItsItems() {
        var service = service();
        var first = create(service);
        var next = service.regenerate(owner, first.id(), source, Set.of(Type.FLASHCARD), Difficulty.HARD);
        assertThat(next.id()).isNotEqualTo(first.id());
        assertThat(store.data).hasSize(2);
        var retained = store.data.get(first.id());
        assertThat(retained.status()).isEqualTo(Status.SUPERSEDED);
        assertThat(retained.replacedBy()).isEqualTo(next.id());
        assertThat(retained.items()).isEqualTo(first.items());
        assertThat(retained.editRevision()).isGreaterThan(first.editRevision());
        assertReason(() -> service.read(owner, first.id()), Reason.DRAFT_REPLACED);
        assertReason(() -> service.update(owner, first.id(), List.of()), Reason.DRAFT_REPLACED);
        assertReason(() -> service.delete(owner, first.id()), Reason.DRAFT_REPLACED);
        assertReason(() -> service.read(new Actor("teacher-b", true), first.id()), Reason.FORBIDDEN);
        assertThat(service.read(owner, next.id())).isEqualTo(next);
    }

    @Test
    void outOfCreditKeepsTheExistingDraftAndStoresNothingNew() {
        var normal = service();
        var first = create(normal);
        var poor = service((s, t, d) -> { throw new DraftException(Reason.INSUFFICIENT_CREDITS); });

        assertReason(() -> poor.regenerate(owner, first.id(), source, Set.of(Type.FLASHCARD), Difficulty.EASY), Reason.INSUFFICIENT_CREDITS);
        assertReason(() -> poor.generate(owner, source, Set.of(Type.FLASHCARD), Difficulty.EASY), Reason.INSUFFICIENT_CREDITS);

        assertThat(store.data).containsOnly(entry(first.id(), first));
        assertThat(normal.read(owner, first.id())).isEqualTo(first);
    }

    @Test
    void failedGenerationOrAtomicSaveLeavesOldRecordActiveAndUnchanged() {
        var normal = service();
        var first = create(normal);
        var broken = service((s, t, d) -> { throw new DraftException(Reason.AI_TIMEOUT); });
        assertReason(() -> broken.regenerate(owner, first.id(), source, Set.of(Type.FLASHCARD), Difficulty.EASY), Reason.AI_TIMEOUT);
        store.fail = true;
        assertReason(() -> normal.regenerate(owner, first.id(), source, Set.of(Type.FLASHCARD), Difficulty.EASY), Reason.STORE_FAILED);
        store.fail = false;
        assertThat(store.data).containsOnly(entry(first.id(), first));
    }

    @Test
    void staleDraftCanBeRegeneratedFromCurrentRevisionButNotEditedAsCurrent() {
        var service = service();
        var first = create(service);
        sources.ref = new SourceRef("roadmap", "node", SourceKind.DRAFT, "r8", null);
        assertReason(() -> service.update(owner, first.id(), List.of()), Reason.SOURCE_CHANGED);
        var next = service.regenerate(owner, first.id(), sources.ref, Set.of(Type.SHORT_ANSWER), Difficulty.EASY);
        assertThat(next.source().revision()).isEqualTo("r8");
        assertThat(store.data.get(first.id()).source().revision()).isEqualTo("r7");
    }

    @Test
    void publishedV1DraftRemainsOnV1WhenLatestDraftChanges() {
        var v1 = new SourceRef("roadmap", "node", SourceKind.PUBLISHED, "published-r1", "v1");
        sources.published = v1;
        var service = service();
        var first = service.generate(owner, v1, Set.of(Type.FLASHCARD), Difficulty.EASY);
        sources.ref = new SourceRef("roadmap", "node", SourceKind.DRAFT, "r8", null);
        var next = service.regenerate(owner, first.id(), v1, Set.of(Type.SHORT_ANSWER), Difficulty.EASY);
        assertThat(service.read(owner, next.id()).source()).isEqualTo(v1);
        assertThat(sources.published).isEqualTo(v1);
        var v2 = new SourceRef("roadmap", "node", SourceKind.PUBLISHED, "published-r2", "v2");
        assertReason(() -> service.regenerate(owner, next.id(), v2, Set.of(Type.FLASHCARD), Difficulty.EASY), Reason.INVALID_REQUEST);
    }

    @Test
    void regenerateCannotSwitchNodeOrCreatorAndStaleReplacementCannotInsertOrphan() {
        var service = service();
        var first = create(service);
        int before = calls;
        assertReason(() -> service.regenerate(new Actor("teacher-b", true), first.id(), source,
                Set.of(Type.FLASHCARD), Difficulty.EASY), Reason.FORBIDDEN);
        var otherNode = new SourceRef("roadmap", "other", SourceKind.DRAFT, "r7", null);
        assertReason(() -> service.regenerate(owner, first.id(), otherNode,
                Set.of(Type.FLASHCARD), Difficulty.EASY), Reason.INVALID_REQUEST);
        assertThat(calls).isEqualTo(before);
        var racing = service((s, t, d) -> {
            service.update(owner, first.id(), List.of());
            return t.stream().map(this::item).toList();
        });
        assertReason(() -> racing.regenerate(owner, first.id(), source,
                Set.of(Type.FLASHCARD), Difficulty.EASY), Reason.CONFLICT);
        assertThat(store.data).hasSize(1);
        assertThat(store.data.get(first.id()).status()).isEqualTo(Status.ACTIVE);
        assertThat(store.data.get(first.id()).items()).isEmpty();
    }

    @Test
    void concurrentRegenerationAllowsOnlyOneSuccessor() {
        var normal = service();
        var first = create(normal);
        var racing = service((s, t, d) -> {
            normal.regenerate(owner, first.id(), source, Set.of(Type.FLASHCARD), Difficulty.EASY);
            return t.stream().map(this::item).toList();
        });
        assertReason(() -> racing.regenerate(owner, first.id(), source,
                Set.of(Type.SHORT_ANSWER), Difficulty.EASY), Reason.CONFLICT);
        assertThat(store.data).hasSize(2);
        assertThat(store.data.values().stream().filter(d -> d.status() == Status.ACTIVE)).hasSize(1);
    }

    @Test
    void validatesCountsAndKeepsOldDraftWhenRegenerationReturnsTooFew() {
        var normal = service();
        var original = normal.generate(owner, source, Set.of(Type.FLASHCARD), Difficulty.EASY);
        int before = calls;
        for (Object invalid : List.of(0, -1, 11, 1.5, "2")) {
            assertReason(() -> normal.generate(owner, source, Set.of(Type.FLASHCARD), Difficulty.EASY,
                    Map.of(Type.FLASHCARD, invalid)), Reason.INVALID_REQUEST);
        }
        assertReason(() -> normal.regenerate(owner, original.id(), source, Set.of(Type.FLASHCARD), Difficulty.EASY,
                Map.of(Type.FLASHCARD, 11)), Reason.INVALID_REQUEST);
        assertThat(calls).isEqualTo(before);
        assertReason(() -> normal.regenerate(owner, original.id(), source, Set.of(Type.FLASHCARD), Difficulty.EASY,
                Map.of(Type.FLASHCARD, 2)), Reason.INVALID_AI_RESPONSE);
        assertThat(store.data).hasSize(1);
        assertThat(store.data.get(original.id())).isEqualTo(original);
    }

    @Test
    void supportsTenAndRejectsElevenAcrossTypes() {
        GenerationPort fake = new GenerationPort() {
            public List<Item> generate(SourceSnapshot source, Set<Type> types, Difficulty difficulty) { throw new AssertionError(); }
            public List<Item> generate(SourceSnapshot source, Set<Type> types, Difficulty difficulty, Map<Type, Integer> counts) {
                return counts.entrySet().stream().flatMap(entry -> java.util.stream.IntStream.range(0, entry.getValue())
                    .mapToObj(i -> new Item(entry.getKey() + "-" + i, entry.getKey(), "Q", "A", "E", List.of()))).toList();
            }
        };
        var counted = service(fake);
        var selected = Set.of(Type.SHORT_ANSWER, Type.FLASHCARD);
        assertThat(counted.generate(owner, source, selected, Difficulty.EASY,
                Map.of(Type.SHORT_ANSWER, 6, Type.FLASHCARD, 4)).items()).hasSize(10);
        assertReason(() -> counted.generate(owner, source, selected, Difficulty.EASY,
                Map.of(Type.SHORT_ANSWER, 6, Type.FLASHCARD, 5)), Reason.INVALID_REQUEST);
    }

    private void assertReason(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, Reason reason) {
        assertThatThrownBy(action).isInstanceOfSatisfying(DraftException.class, e -> {
            assertThat(e.reason()).isEqualTo(reason);
            assertThat(e.getMessage()).isEqualTo(reason.name());
            assertThat(e.getCause()).isNull();
        });
    }

    private final class FakeSource implements SourcePort {
        SourceRef ref = source;
        String text = "String is immutable.";
        boolean current = true;
        boolean denied;
        String ownerId = owner.userId();
        SourceRef published;
        public SourceSnapshot loadForEditing(Actor actor, SourceRef requested) {
            if (denied) throw new DraftException(Reason.FORBIDDEN);
            if (!current) throw new DraftException(Reason.SOURCE_CHANGED);
            return new SourceSnapshot(requested.equals(published) ? published : ref, text, ownerId);
        }
    }
    private static final class MemoryStore implements DraftStore {
        final Map<String, KnowledgeCheckDraft> data = new HashMap<>();
        boolean fail;
        public Optional<KnowledgeCheckDraft> find(String id) { return Optional.ofNullable(data.get(id)); }
        private void checkFailure() {
            if (fail) throw new IllegalStateException("private DB detail");
        }
        public synchronized boolean insert(KnowledgeCheckDraft draft) {
            checkFailure();
            if (data.containsKey(draft.id())) return false;
            data.put(draft.id(), draft); return true;
        }
        public synchronized boolean update(KnowledgeCheckDraft expected, KnowledgeCheckDraft updated) {
            checkFailure();
            if (!expected.equals(data.get(expected.id()))) return false;
            data.put(updated.id(), updated); return true;
        }
        public synchronized boolean replace(KnowledgeCheckDraft expected, KnowledgeCheckDraft superseded, KnowledgeCheckDraft next) {
            checkFailure();
            if (!expected.equals(data.get(expected.id())) || data.containsKey(next.id())) return false;
            data.put(superseded.id(), superseded); data.put(next.id(), next); return true;
        }
        public synchronized boolean delete(KnowledgeCheckDraft expected) {
            checkFailure();
            return data.remove(expected.id(), expected);
        }
    }
}
