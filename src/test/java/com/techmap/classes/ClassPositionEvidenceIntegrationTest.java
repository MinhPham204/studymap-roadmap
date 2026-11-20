package com.techmap.classes;

import com.mongodb.client.*;
import com.techmap.learning.entity.*;
import com.techmap.learning.repository.*;
import com.techmap.learning.repository.impl.AssignmentRepository;
import com.techmap.learning.repository.impl.AssignmentSubmissionRepository;
import com.techmap.learning.service.*;
import com.techmap.learning.service.impl.*;
import com.techmap.learning.mapper.*;
import com.techmap.learning.dto.request.*;
import com.techmap.learning.dto.request.assignment.SubmitAssignmentRequest;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.repository.support.MongoRepositoryFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "C1_TEST_MONGO_URI", matches = ".+")
class ClassPositionEvidenceIntegrationTest {
    MongoClient client;
    MongoTemplate mongo;
    @AfterEach void cleanup() {
        SecurityContextHolder.clearContext();
        if (mongo != null) {
            if (!mongo.getDb().getName().startsWith("c2_evidence_")) throw new IllegalStateException("Unsafe test database");
            mongo.getDb().drop();
        }
        if (client != null) client.close();
    }

    @Test void quizAndAssignmentResultsRemainIndependentAcrossPositionsClassesAndSourceEdits() {
        client = MongoClients.create(System.getenv("C1_TEST_MONGO_URI"));
        mongo = new MongoTemplate(client, "c2_evidence_" + UUID.randomUUID().toString().replace("-", ""));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("student", "test", List.of()));
        var factory = new MongoRepositoryFactory(mongo);
        var quizRepository = mock(QuizRepository.class);
        var assignmentRepository = factory.getRepository(AssignmentRepository.class);
        var attempts = factory.getRepository(QuizAttemptRepository.class);
        var submissions = factory.getRepository(AssignmentSubmissionRepository.class);
        var roadmaps = mock(RoadMapRepository.class);
        var versions = mock(RoadmapVersionService.class);
        var attachments = new ArrayList<RoadmapActivityAttachment>();
        for (var type : List.of(RoadmapActivityAttachment.AssetType.QUIZ, RoadmapActivityAttachment.AssetType.ASSIGNMENT)) {
            for (String position : List.of("one", "two")) attachments.add(RoadmapActivityAttachment.builder()
                    .logicalActivityId(type + "-" + position).nodeId("node-" + position).assetType(type).assetId(type.name()).build());
        }
        when(versions.getCurrent("roadmap")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap").attachments(attachments).build());
        var allocations = new ClassRoadmapAllocationService(mongo, roadmaps, versions);
        for (String id : List.of("a", "b")) {
            Classroom classroom = new Classroom(); classroom.setId("class-" + id); classroom.setOwnerId(id.equals("a") ? "teacher" : "teacher-b");
            classroom.setStudents(List.of(new Classroom.Student("student", "Student", Instant.now()))); mongo.insert(classroom);
            mongo.insert(ClassRoadmapAllocation.builder().id(id).classId(classroom.getId()).roadmapId("roadmap")
                    .nodeDeadlines(Map.of("node-one", Instant.parse("2020-01-01T00:00:00Z"), "node-two", Instant.parse("2030-01-01T00:00:00Z"))).build());
        }
        Option option = Option.builder().optionText("Correct").isCorrect(true).build(); option.setId("option");
        Question question = Question.builder().questionText("Question").questionType(com.techmap.learning.enums.QuestionType.MULTIPLE_CHOICE)
                .options(List.of(option)).build(); question.setId("question");
        Quiz quiz = Quiz.builder().title("Original quiz").teacherId("teacher").roadmapId("roadmap").visible(true)
                .maxAttempts(1).questions(List.of(question)).build(); quiz.setId("QUIZ"); mongo.insert(quiz);
        when(quizRepository.findByIdAndNotDeleted("QUIZ")).thenReturn(Optional.of(quiz));
        var quizService = new QuizAttemptServiceImpl(quizRepository, attempts, new QuizAttemptMapper(),
                mock(com.techmap.learning.knowledgecheck.AiPublicationAccess.class), mongo, allocations,
                mock(LearningRedoRequirementService.class), mock(VideoQuizGateService.class), mock(ResourceStudyService.class));
        var first = quizService.startAttemptWithQuestions("QUIZ", "student", "Student", "a", "QUIZ-one");
        var second = quizService.startAttemptWithQuestions("QUIZ", "student", "Student", "a", "QUIZ-two");
        var otherClass = quizService.startAttemptWithQuestions("QUIZ", "student", "Student", "b", "QUIZ-one");
        assertThat(Set.of(first.getAttemptId(), second.getAttemptId(), otherClass.getAttemptId())).hasSize(3);
        var answer = SubmitQuizRequest.builder().answers(List.of(AnswerSubmission.builder().questionId("question").selectedOptionId("option").build())).build();
        assertThat(quizService.submitAttempt(first.getAttemptId(), answer, "student").getLate()).isTrue();
        assertThat(quizService.submitAttempt(second.getAttemptId(), answer, "student").getLate()).isFalse();
        assertThat(quizService.getAttemptCount("QUIZ", "student", "a", "QUIZ-one")).isEqualTo(1);
        quiz.setTitle("Edited quiz"); mongo.save(quiz);
        assertThat(quizService.getAttemptById(first.getAttemptId(), "student", false).getQuizTitle()).isEqualTo("Original quiz");

        Assignment assignment = Assignment.builder().teacherId("teacher").roadmapId("roadmap").title("Original assignment")
                .type(com.techmap.learning.enums.EAssignmentType.TEXT_SUBMISSION).visible(true).endDate(new Date(0)).build();
        assignment.setId("ASSIGNMENT"); assignmentRepository.save(assignment);
        mongo.indexOps(AssignmentSubmission.class).ensureIndex(new org.springframework.data.mongodb.core.index.Index()
                .on("assignment_id", org.springframework.data.domain.Sort.Direction.ASC).on("student_id", org.springframework.data.domain.Sort.Direction.ASC)
                .on("submission_round", org.springframework.data.domain.Sort.Direction.ASC).unique().named(com.techmap.learning.migration.AssignmentSubmissionRoundIndexMigration.ROUND_INDEX));
        new com.techmap.learning.migration.AssignmentAllocationIndexMigration(mongo).apply();
        var submissionService = new AssignmentSubmissionServiceImpl(assignmentRepository, submissions,
                org.mapstruct.factory.Mappers.getMapper(AssignmentSubmissionMapper.class), roadmaps,
                mock(com.techmap.roadmap.grpc.client.IStorageGrpcClient.class), mock(com.techmap.roadmap.grpc.client.IProfileGrpcClient.class),
                allocations, mongo, mock(LearningRedoRequirementService.class),
                new com.techmap.learning.service.SubmissionTextPolicy(
                        new com.techmap.learning.service.SubmissionHtmlSanitizer(), 1_000));
        var submittedIds = new HashSet<String>();
        for (String allocationId : List.of("a", "b")) for (String position : List.of("one", "two")) {
            var result = submissionService.submit("ASSIGNMENT", SubmitAssignmentRequest.builder().textContent("Answer")
                    .allocationId(allocationId).logicalActivityId("ASSIGNMENT-" + position).build());
            submittedIds.add(result.getId()); assertThat(result.getLate()).isEqualTo(position.equals("one"));
        }
        assertThat(submittedIds).hasSize(4);
        assertThatThrownBy(() -> new com.techmap.learning.migration.AssignmentSubmissionRoundIndexMigration(mongo).rollback())
                .isInstanceOf(IllegalStateException.class);
        assertThat(attempts.findByQuizIdAndStudentId("QUIZ", "student")).isEmpty();
        assertThat(submissions.findByAssignmentIdAndStudentIdAndIsDeletedFalse("ASSIGNMENT", "student")).isEmpty();
        assignment.setTitle("Edited assignment"); assignmentRepository.save(assignment);
        assertThat(submissions.findAll()).allSatisfy(value -> assertThat(value.getAssignmentTitleSnapshot()).isEqualTo("Original assignment"));
        assertThatThrownBy(() -> quizService.getAttemptById(otherClass.getAttemptId(), "teacher", true))
                .isInstanceOfSatisfying(com.techmap.learning.exception.AppException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(com.techmap.learning.exception.ErrorCode.ACCESS_DENIED));
        assertThat(quizService.getAttemptById(otherClass.getAttemptId(), "teacher-b", true).getId()).isEqualTo(otherClass.getAttemptId());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher", "test", List.of()));
        assertThatThrownBy(() -> submissionService.getSubmissions("ASSIGNMENT", 1, 10, "b", "ASSIGNMENT-one"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher-b", "test", List.of()));
        assertThat(submissionService.getSubmissions("ASSIGNMENT", 1, 10, "b", "ASSIGNMENT-one").getTotalElements()).isEqualTo(1);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("student", "test", List.of()));
        Classroom classA = mongo.findById("class-a", Classroom.class); classA.setStudents(List.of()); mongo.save(classA);
        assertThatThrownBy(() -> quizService.getAttemptById(first.getAttemptId(), "student", false)).isInstanceOf(com.techmap.shared.exception.AppException.class);
        assertThatThrownBy(() -> submissionService.getMySubmission("ASSIGNMENT", "a", "ASSIGNMENT-one")).isInstanceOf(com.techmap.shared.exception.AppException.class);
        assertThat(submissionService.getMySubmission("ASSIGNMENT", "b", "ASSIGNMENT-one").getId()).isIn(submittedIds);
    }
}
