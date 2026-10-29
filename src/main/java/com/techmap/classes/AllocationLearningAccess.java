package com.techmap.classes;

import com.techmap.learning.entity.*;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class AllocationLearningAccess {
    private final ClassAllocationService allocations;
    private final PublishedVersionService versions;
    private final ClassService classes;
    private final MongoTemplate mongo;

    public record AssignedFlashcard(LearningScope scope, String className, String roadmapName, FlashcardSet set) {}

    public java.util.List<AssignedFlashcard> availableFlashcards(String userId) {
        var result = new java.util.ArrayList<AssignedFlashcard>();
        for (var assigned : allocations.assignedRoadmaps(userId)) {
            if (!assigned.started()) continue;
            var allocation = allocations.access(assigned.classId(), assigned.allocationId(), userId, true);
            var version = versions.require(allocation.getVersionId());
            for (var set : version.getFlashcards()) {
                if (!allocation.getContentKeys().contains("FLASHCARD:" + set.getId())) continue;
                var scope = new LearningScope(allocation.getClassId(), allocation.getId(), version.getId(), set.getId());
                result.add(new AssignedFlashcard(scope, assigned.className(), version.getName(), copy(set, FlashcardSet.class)));
            }
        }
        return result;
    }

    public ClassAllocation check(LearningScope scope, String kind, String userId, boolean write) {
        var a = allocations.access(scope.classId(), scope.allocationId(), userId, true);
        var v = versions.require(scope.versionId());
        if (!Objects.equals(v.getRoadmapId(), a.getRoadmapId())) denied();
        boolean current = Objects.equals(a.getVersionId(), scope.versionId());
        if (!a.getVersionContents().getOrDefault(scope.versionId(), java.util.List.of())
                .contains(kind + ":" + scope.contentId())) denied();
        if (write && (!current || !a.getContentKeys().contains(kind + ":" + scope.contentId()))) denied();
        // Old-version evidence remains readable, but cannot be relabelled or written under the new version.
        return a;
    }

    public Quiz quiz(LearningScope scope, String userId) {
        check(scope, "QUIZ", userId, true);
        var q = copy(versions.require(scope.versionId()).getQuizzes().stream()
                .filter(x -> x.getId().equals(scope.contentId())).findFirst().orElseThrow(() -> new AppException(ErrorCode.FORBIDDEN)), Quiz.class);
        q.setId(scope.instanceId()); q.setScope(scope); q.setTeacherId(classes.detail(scope.classId(), userId).ownerId());
        q.setVisible(true); q.setStartDate(null); q.setEndDate(null);
        return q;
    }

    public FlashcardSet flashcards(LearningScope scope, String userId, boolean write) {
        check(scope, "FLASHCARD", userId, write);
        var f = copy(versions.require(scope.versionId()).getFlashcards().stream()
                .filter(x -> x.getId().equals(scope.contentId())).findFirst().orElseThrow(() -> new AppException(ErrorCode.FORBIDDEN)), FlashcardSet.class);
        f.setId(scope.instanceId());
        return f;
    }

    public Assignment assignment(LearningScope scope, String userId, boolean write) {
        check(scope, "ASSIGNMENT", userId, write);
        var a = copy(versions.require(scope.versionId()).getAssignments().stream()
                .filter(x -> x.getId().equals(scope.contentId())).findFirst().orElseThrow(() -> new AppException(ErrorCode.FORBIDDEN)), Assignment.class);
        a.setId(scope.instanceId()); a.setTeacherId(classes.detail(scope.classId(), userId).ownerId());
        return a;
    }

    public java.time.Instant deadline(LearningScope scope, String nodeId, String userId) {
        return allocations.effectiveDeadline(allocations.access(scope.classId(), scope.allocationId(), userId, true), nodeId);
    }

    public void owner(LearningScope scope, String userId) {
        if (!classes.detail(scope.classId(), userId).owner()) denied();
    }

    private <T> T copy(T value, Class<T> type) {
        var doc = new Document(); mongo.getConverter().write(value, doc);
        return mongo.getConverter().read(type, doc);
    }
    private void denied() { throw new AppException(ErrorCode.FORBIDDEN); }
}
