package com.techmap.roadmap.grpc.server;

import com.memap.grpc.roadmap.CanAccessRoadmapFileRequest;
import com.memap.grpc.roadmap.CanAccessRoadmapFileResponse;
import com.memap.grpc.roadmap.CanAccessQuizAttemptFileRequest;
import com.memap.grpc.roadmap.FileReferenceRequest;
import com.memap.grpc.roadmap.FileReferenceResponse;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassActivityPlacement;
import com.techmap.classes.ClassResourcePlacement;
import com.techmap.classes.Classroom;
import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.entity.Option;
import com.techmap.learning.entity.Question;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import io.grpc.stub.StreamObserver;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.classes.ClassRoadmapAllocationService;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RoadmapGrpcFileAccessTest {
    private final RoadMapRepository roadmaps = mock(RoadMapRepository.class);
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
    private final RoadmapGrpcService service = new RoadmapGrpcService(roadmaps, mongo, allocations, new ObjectMapper());

    @Test
    void classResourceRequiresMembershipOfItsOwnAllocationEvenForPublicRoadmap() {
        RoadMap roadmap = new RoadMap();
        roadmap.setScope(EAccessStatusRoadmap.PUBLIC);
        when(roadmaps.findByIdAndIsDeletedFalse("r1")).thenReturn(Optional.of(roadmap));
        when(mongo.find(any(Query.class), eq(ClassResourcePlacement.class))).thenReturn(List.of(
                ClassResourcePlacement.builder().id("placement-a").allocationId("a1").roadmapId("r1").active(true)
                        .resource(ResourceNode.builder().fileId("class-file").build()).build()));
        when(mongo.findById("a1", ClassRoadmapAllocation.class)).thenReturn(
                ClassRoadmapAllocation.builder().id("a1").classId("c1").roadmapId("r1").build());
        when(mongo.findById("a2", ClassRoadmapAllocation.class)).thenReturn(
                ClassRoadmapAllocation.builder().id("a2").classId("c2").roadmapId("r1").build());
        Classroom classA = new Classroom(); classA.setId("c1"); classA.setOwnerId("teacher-a");
        classA.setStudents(List.of(new Classroom.Student("student-a", "A", null)));
        Classroom classB = new Classroom(); classB.setId("c2"); classB.setOwnerId("teacher-b");
        classB.setStudents(List.of(new Classroom.Student("student-b", "B", null)));
        when(mongo.findById("c1", Classroom.class)).thenReturn(classA);
        when(mongo.findById("c2", Classroom.class)).thenReturn(classB);
        assertThat(check("class-file", "student-a").getAllowed()).isTrue();
        assertThat(check("class-file", "teacher-a").getAllowed()).isTrue();
        assertThat(check("class-file", "teacher-b").getAllowed()).isFalse();
        assertThat(check("class-file", "student-b").getAllowed()).isFalse();
        assertThat(check("class-file", "").getAllowed()).isFalse();
        assertThat(check("class-file", "").getScope()).isEqualTo("ALLOCATION");
    }

    @Test
    void anonymousCanAccessFileOnlyWhenItIsInCurrentPublishedPublicSnapshot() {
        RoadMap roadmap = new RoadMap();
        roadmap.setScope(EAccessStatusRoadmap.PUBLIC);
        when(roadmaps.findByIdAndIsDeletedFalse("r1")).thenReturn(Optional.of(roadmap));
        when(mongo.findById("r1", RoadmapDraft.class)).thenReturn(null);
        RoadmapPublishedCurrent current = RoadmapPublishedCurrent.builder()
                .roadmapId("r1").nodes(List.of(Node.builder().resources(List.of(
                        ResourceNode.builder().fileId("f1").title("Notes").url("/file/f1/access").build()
                )).build())).build();
        when(mongo.findById("r1", RoadmapPublishedCurrent.class)).thenReturn(current);
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(AssignmentSubmission.class))).thenReturn(List.of());

        CanAccessRoadmapFileResponse allowed = check("f1", "");
        CanAccessRoadmapFileResponse unrelated = check("f2", "");

        assertThat(allowed.getAllowed()).isTrue();
        assertThat(allowed.getScope()).isEqualTo("PUBLISHED");
        assertThat(allowed.getVerified()).isTrue();
        assertThat(unrelated.getAllowed()).isFalse();
        assertThat(unrelated.getVerified()).isTrue();
    }

    @Test
    void lookupFailureIsNotReportedAsVerifiedNoReference() {
        when(roadmaps.findByIdAndIsDeletedFalse("r1")).thenThrow(new IllegalStateException("database unavailable"));
        when(mongo.findById("r1", RoadmapDraft.class)).thenReturn(null);
        when(mongo.findById("r1", RoadmapPublishedCurrent.class)).thenReturn(null);
        when(mongo.find(any(Query.class), eq(AssignmentSubmission.class))).thenThrow(
                new IllegalStateException("evidence source unavailable"));

        CanAccessRoadmapFileResponse result = check("file", "");

        assertThat(result.getScope()).isEqualTo("UNKNOWN");
        assertThat(result.getVerified()).isFalse();
    }

    @Test
    void draftOnlyFileIsVisibleOnlyToRoadmapEditor() {
        RoadMap roadmap = new RoadMap();
        roadmap.setOwnerId("owner");
        when(roadmaps.findByIdAndIsDeletedFalse("r1")).thenReturn(Optional.of(roadmap));
        RoadmapDraft draft = RoadmapDraft.empty("r1");
        draft.setNodes(List.of(Node.builder().resources(List.of(ResourceNode.builder().fileId("draft-file").build())).build()));
        when(mongo.findById("r1", RoadmapDraft.class)).thenReturn(draft);
        when(mongo.findById("r1", RoadmapPublishedCurrent.class)).thenReturn(null);
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(AssignmentSubmission.class))).thenReturn(List.of());

        assertThat(check("draft-file", "owner").getAllowed()).isTrue();
        assertThat(check("draft-file", "guest").getAllowed()).isFalse();
    }

    @Test
    void privatePublishedFileRequiresRoadmapPermissionOrActiveAllocation() {
        RoadMap roadmap = new RoadMap();
        roadmap.setScope(EAccessStatusRoadmap.GROUP);
        when(roadmaps.findByIdAndIsDeletedFalse("r1")).thenReturn(Optional.of(roadmap));
        when(mongo.findById("r1", RoadmapDraft.class)).thenReturn(null);
        when(mongo.findById("r1", RoadmapPublishedCurrent.class)).thenReturn(RoadmapPublishedCurrent.builder()
                .roadmapId("r1").nodes(List.of(Node.builder().resources(List.of(ResourceNode.builder().fileId("private-file").build())).build())).build());
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(AssignmentSubmission.class))).thenReturn(List.of());
        assertThat(check("private-file", "guest").getAllowed()).isFalse();

        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(
                ClassRoadmapAllocation.builder().id("a1").classId("c1").roadmapId("r1").build(),
                ClassRoadmapAllocation.builder().id("a2").classId("c2").roadmapId("r1").build()));
        Classroom classroom = new Classroom();
        classroom.setId("c1");
        classroom.setStudents(List.of(new Classroom.Student("learner", "Learner", null)));
        Classroom secondClass = new Classroom();
        secondClass.setId("c2");
        secondClass.setStudents(List.of(new Classroom.Student("learner-2", "Learner 2", null)));
        when(mongo.findById("c1", Classroom.class)).thenReturn(classroom);
        when(mongo.findById("c2", Classroom.class)).thenReturn(secondClass);
        assertThat(check("private-file", "learner").getAllowed()).isTrue();
        assertThat(check("private-file", "learner-2").getAllowed()).isTrue();
    }

    @Test
    void assignmentEvidenceRemainsAvailableToItsLearnerAndNotToOtherLearners() {
        AssignmentSubmission submission = AssignmentSubmission.builder().roadmapId("r1")
                .studentId("student-1").fileIds(List.of("evidence-file")).build();
        when(roadmaps.findByIdAndIsDeletedFalse("r1")).thenReturn(Optional.empty());
        when(mongo.findById("r1", RoadmapDraft.class)).thenReturn(null);
        when(mongo.findById("r1", RoadmapPublishedCurrent.class)).thenReturn(null);
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(AssignmentSubmission.class))).thenReturn(List.of(submission));

        assertThat(check("evidence-file", "student-1").getAllowed()).isTrue();
        assertThat(check("evidence-file", "student-2").getAllowed()).isFalse();
    }

    @Test
    void assignmentEvidenceIsReadableByResponsibleClassTeacherButNotAnotherTeacher() {
        AssignmentSubmission submission = AssignmentSubmission.builder().roadmapId("r1").allocationId("a1")
                .studentId("student-1").fileIds(List.of("evidence-file")).build();
        when(roadmaps.findByIdAndIsDeletedFalse("r1")).thenReturn(Optional.empty());
        when(mongo.findById("r1", RoadmapDraft.class)).thenReturn(null);
        when(mongo.findById("r1", RoadmapPublishedCurrent.class)).thenReturn(null);
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(AssignmentSubmission.class))).thenReturn(List.of(submission));
        when(mongo.findById("a1", ClassRoadmapAllocation.class)).thenReturn(
                ClassRoadmapAllocation.builder().id("a1").classId("c1").build());
        Classroom classroom = new Classroom(); classroom.setOwnerId("teacher-1");
        when(mongo.findById("c1", Classroom.class)).thenReturn(classroom);

        assertThat(check("evidence-file", "teacher-1").getAllowed()).isTrue();
        assertThat(check("evidence-file", "teacher-2").getAllowed()).isFalse();
    }

    @Test
    void quizAttemptImageAccessRequiresExactSnapshotFileAndAttemptLearner() {
        Quiz snapshot = Quiz.builder().teacherId("teacher").questions(List.of(Question.builder()
                .imageUrl("/file/question-image/download")
                .options(List.of(Option.builder().imageUrl("/file/option-image/download").build()))
                .build())).build();
        QuizAttempt attempt = QuizAttempt.builder().studentId("student").quiz(snapshot).build();
        when(mongo.findById("attempt-1", QuizAttempt.class)).thenReturn(attempt);

        assertThat(checkAttempt("attempt-1", "option-image", "student").getAllowed()).isTrue();
        assertThat(checkAttempt("attempt-1", "unrelated-image", "student").getAllowed()).isFalse();
        assertThat(checkAttempt("attempt-1", "option-image", "other-student").getAllowed()).isFalse();
    }

    @Test
    void classAttemptImageAccessChecksHistoricalAllocationMembership() {
        Quiz snapshot = Quiz.builder().teacherId("teacher").roadmapId("r1").questions(List.of(Question.builder()
                .options(List.of(Option.builder().imageUrl("/file/history-image/download").build())).build())).build();
        snapshot.setId("quiz-history");
        QuizAttempt attempt = QuizAttempt.builder().quizId("quiz-history").assetId("quiz-history").roadmapId("r1")
                .studentId("student").allocationId("allocation-1")
                .roadmapVersionId("roadmap-version-1").quiz(snapshot).build();
        when(mongo.findById("attempt-history", QuizAttempt.class)).thenReturn(attempt);

        assertThat(checkAttempt("attempt-history", "history-image", "student").getAllowed()).isTrue();
        assertThat(checkAttempt("attempt-history", "history-image", "other-student").getAllowed()).isFalse();
        org.mockito.Mockito.verify(allocations).requireHistoricalLearnerVersion(
                "allocation-1", "r1", "roadmap-version-1", "student");
    }

    @Test
    void classOnlyQuizImageAccessUsesAttemptLearningContextWhenQuizHasNoRoadmapId() {
        Quiz classOnlyQuiz = Quiz.builder().teacherId("teacher").roadmapId(null)
                .questions(List.of(Question.builder().options(List.of(
                        Option.builder().imageUrl("/file/class-only-image/download").build())).build()))
                .build();
        classOnlyQuiz.setId("quiz-class-only");
        QuizAttempt attempt = QuizAttempt.builder().quizId("quiz-class-only")
                .assetId("quiz-class-only").studentId("student").allocationId("allocation-1")
                .roadmapId("r1").roadmapVersionId("roadmap-version-1").logicalActivityId("logical-1")
                .placementId("placement-1").quiz(classOnlyQuiz).build();
        attempt.setId("attempt-class-only");
        when(mongo.findById("attempt-class-only", QuizAttempt.class)).thenReturn(attempt);
        when(mongo.findById("placement-1", ClassActivityPlacement.class)).thenReturn(ClassActivityPlacement.builder()
                .id("placement-1").allocationId("allocation-1").roadmapId("r1").logicalActivityId("logical-1")
                .assetType(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ)
                .assetId("quiz-class-only").active(false).build());
        when(allocations.requireHistoricalLearnerVersion("allocation-1", "r1", "roadmap-version-1", "student"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-1").roadmapId("r1").build());

        assertThat(checkAttempt("attempt-class-only", "class-only-image", "student").getAllowed()).isTrue();
        assertThat(checkAttempt("attempt-class-only", "class-only-image", "other-student").getAllowed()).isFalse();
        org.mockito.Mockito.verify(allocations).requireHistoricalLearnerVersion(
                "allocation-1", "r1", "roadmap-version-1", "student");
    }

    @Test
    void classOnlyQuizImageAccessRejectsMismatchedAssetOrUnverifiedHistoricalContext() {
        Quiz classOnlyQuiz = Quiz.builder().roadmapId(null).questions(List.of(
                Question.builder().imageUrl("/file/class-only-image/download").build())).build();
        classOnlyQuiz.setId("quiz-class-only");
        QuizAttempt attempt = QuizAttempt.builder().quizId("quiz-class-only").assetId("different-quiz")
                .studentId("student").allocationId("allocation-1").roadmapId("r1")
                .roadmapVersionId("roadmap-version-1").logicalActivityId("logical-1")
                .placementId("placement-1").quiz(classOnlyQuiz).build();
        attempt.setId("attempt-class-only");
        when(mongo.findById("attempt-class-only", QuizAttempt.class)).thenReturn(attempt);
        when(mongo.findById("placement-1", ClassActivityPlacement.class)).thenReturn(ClassActivityPlacement.builder()
                .id("placement-1").allocationId("allocation-1").roadmapId("r1").logicalActivityId("logical-1")
                .assetType(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ)
                .assetId("quiz-class-only").build());
        assertThat(checkAttempt("attempt-class-only", "class-only-image", "student").getAllowed()).isFalse();

        attempt.setAssetId("quiz-class-only");
        when(allocations.requireHistoricalLearnerVersion("allocation-1", "r1", "roadmap-version-1", "student"))
                .thenThrow(new IllegalStateException("not enrolled in historical allocation"));
        assertThat(checkAttempt("attempt-class-only", "class-only-image", "student").getAllowed()).isFalse();
    }

    @Test
    void learningFileReferenceCheckFindsOptionIllustrations() {
        when(mongo.exists(any(Query.class), eq(Question.class))).thenReturn(true);
        AtomicReference<FileReferenceResponse> response = new AtomicReference<>();
        service.isLearningFileReferenced(FileReferenceRequest.newBuilder().setFileId("option-image").build(), new StreamObserver<>() {
            @Override public void onNext(FileReferenceResponse value) { response.set(value); }
            @Override public void onError(Throwable error) { throw new AssertionError(error); }
            @Override public void onCompleted() { }
        });
        assertThat(response.get().getVerified()).isTrue();
        assertThat(response.get().getReferenced()).isTrue();
    }

    private CanAccessRoadmapFileResponse check(String fileId, String userId) {
        AtomicReference<CanAccessRoadmapFileResponse> response = new AtomicReference<>();
        service.canAccessRoadmapFile(CanAccessRoadmapFileRequest.newBuilder()
                .setRoadmapId("r1").setFileId(fileId).setUserId(userId).build(), new StreamObserver<>() {
            @Override public void onNext(CanAccessRoadmapFileResponse value) { response.set(value); }
            @Override public void onError(Throwable error) { throw new AssertionError(error); }
            @Override public void onCompleted() { }
        });
        return response.get();
    }

    private CanAccessRoadmapFileResponse checkAttempt(String attemptId, String fileId, String userId) {
        AtomicReference<CanAccessRoadmapFileResponse> response = new AtomicReference<>();
        service.canAccessQuizAttemptFile(CanAccessQuizAttemptFileRequest.newBuilder()
                .setAttemptId(attemptId).setFileId(fileId).setUserId(userId).build(), new StreamObserver<>() {
            @Override public void onNext(CanAccessRoadmapFileResponse value) { response.set(value); }
            @Override public void onError(Throwable error) { throw new AssertionError(error); }
            @Override public void onCompleted() { }
        });
        return response.get();
    }
}
