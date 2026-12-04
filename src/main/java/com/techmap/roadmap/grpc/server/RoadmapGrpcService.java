package com.techmap.roadmap.grpc.server;

import com.memap.grpc.roadmap.*;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassActivityPlacement;
import com.techmap.classes.Classroom;
import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.learning.entity.Question;
import com.techmap.learning.entity.Option;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * gRPC service for roadmap lookups.
 * Provides lightweight endpoints for fetching roadmap names by ID.
 */
@Slf4j
@GrpcService
@RequiredArgsConstructor
public class RoadmapGrpcService extends RoadmapLookupServiceGrpc.RoadmapLookupServiceImplBase {

  private final RoadMapRepository roadMapRepository;
  private final MongoTemplate mongo;
  private final ClassRoadmapAllocationService allocations;
  private final ObjectMapper objectMapper;
  private com.techmap.learning.community.CommunityFileAccess communityFiles;

  /** Optional so the service can be built without Community in unit tests; a missing bean fails closed. */
  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setCommunityFiles(com.techmap.learning.community.CommunityFileAccess communityFiles) {
    this.communityFiles = communityFiles;
  }

  /**
   * Get roadmap name by ID (single lookup).
   *
   * @param request          the request containing roadmap_id
   * @param responseObserver the response observer
   */
  @Override
  public void getRoadmapName(GetRoadmapNameRequest request, StreamObserver<RoadmapNameResponse> responseObserver) {
    String roadmapId = request.getRoadmapId();
    log.debug("gRPC getRoadmapName called for id: {}", roadmapId);

    try {
      RoadmapNameResponse.Builder responseBuilder = RoadmapNameResponse.newBuilder()
          .setRoadmapId(roadmapId);

      if (roadmapId == null || roadmapId.isBlank()) {
        responseBuilder.setFound(false).setName("");
      } else {
        roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)
            .ifPresentOrElse(
                roadMap -> responseBuilder.setFound(true).setName(roadMap.getName()),
                () -> responseBuilder.setFound(false).setName(""));
      }

      responseObserver.onNext(responseBuilder.build());
      responseObserver.onCompleted();
    } catch (Exception e) {
      log.error("Error fetching roadmap name for id {}: {}", roadmapId, e.getMessage(), e);
      // Return graceful response instead of error
      responseObserver.onNext(RoadmapNameResponse.newBuilder()
          .setRoadmapId(roadmapId)
          .setFound(false)
          .setName("")
          .build());
      responseObserver.onCompleted();
    }
  }

  /**
   * Get multiple roadmap names by IDs (batch lookup).
   *
   * @param request          the request containing list of roadmap_ids
   * @param responseObserver the response observer
   */
  @Override
  public void getRoadmapNames(GetRoadmapNamesRequest request, StreamObserver<RoadmapNamesResponse> responseObserver) {
    List<String> roadmapIds = request.getRoadmapIdsList();
    log.debug("gRPC getRoadmapNames called for {} ids", roadmapIds.size());

    try {
      RoadmapNamesResponse.Builder responseBuilder = RoadmapNamesResponse.newBuilder();

      if (roadmapIds != null && !roadmapIds.isEmpty()) {
        // Filter out null/blank ids
        List<String> validIds = roadmapIds.stream()
            .filter(id -> id != null && !id.isBlank())
            .collect(Collectors.toList());

        if (!validIds.isEmpty()) {
          // Batch fetch all roadmaps
          List<RoadMap> roadMaps = roadMapRepository.findAllById(validIds);

          // Build map of id -> name
          Map<String, String> roadmapNames = roadMaps.stream()
              .filter(rm -> rm != null && !Boolean.TRUE.equals(rm.getIsDeleted()))
              .collect(Collectors.toMap(
                  RoadMap::getId,
                  rm -> rm.getName() != null ? rm.getName() : "",
                  (existing, replacement) -> existing // Keep first in case of duplicates
              ));

          responseBuilder.putAllRoadmapNames(roadmapNames);
        }
      }

      responseObserver.onNext(responseBuilder.build());
      responseObserver.onCompleted();
    } catch (Exception e) {
      log.error("Error fetching roadmap names for {} ids: {}", roadmapIds.size(), e.getMessage(), e);
      // Return empty map on error (graceful degradation)
      responseObserver.onNext(RoadmapNamesResponse.newBuilder().build());
      responseObserver.onCompleted();
    }
  }

  /**
   * Get roadmap IDs where a user has access permissions.
   * Returns empty list if user has no roadmaps or on error (graceful
   * degradation).
   *
   * @param request          the request containing user_id
   * @param responseObserver the response observer
   */
  @Override
  public void getRoadmapIdsByUser(GetRoadmapIdsByUserRequest request,
      StreamObserver<GetRoadmapIdsByUserResponse> responseObserver) {
    String userId = request.getUserId();
    log.debug("gRPC getRoadmapIdsByUser called for userId: {}", userId);

    try {
      GetRoadmapIdsByUserResponse.Builder responseBuilder = GetRoadmapIdsByUserResponse.newBuilder();

      if (userId != null && !userId.isBlank()) {
        List<String> roadmapIds = roadMapRepository.findByPermissions_UserIdAndIsDeletedFalse(userId)
            .stream()
            .map(RoadMap::getId)
            .collect(Collectors.toList());

        responseBuilder.addAllRoadmapIds(roadmapIds);
        log.debug("Found {} roadmap IDs for userId: {}", roadmapIds.size(), userId);
      }

      responseObserver.onNext(responseBuilder.build());
      responseObserver.onCompleted();
    } catch (Exception e) {
      log.error("Error fetching roadmap IDs for userId {}: {}", userId, e.getMessage(), e);
      // Return empty list on error (graceful degradation)
      responseObserver.onNext(GetRoadmapIdsByUserResponse.newBuilder().build());
      responseObserver.onCompleted();
    }
  }

  /**
   * Validate that a roadmap exists and the user has edit access, returning the canonical owner.
   * Returns found=false when the roadmap does not exist or is deleted.
   * Returns allowed=false when the user lacks edit permission.
   * roadmap_owner_id is only populated when found=true.
   */
  @Override
  public void validateRoadmapStorageContext(ValidateRoadmapStorageContextRequest request,
      StreamObserver<ValidateRoadmapStorageContextResponse> responseObserver) {
    String roadmapId = request.getRoadmapId();
    String userId = request.getUserId();
    log.debug("gRPC validateRoadmapStorageContext called for roadmapId={} userId={}", roadmapId, userId);

    try {
      ValidateRoadmapStorageContextResponse.Builder builder = ValidateRoadmapStorageContextResponse.newBuilder()
          .setRoadmapId(roadmapId != null ? roadmapId : "")
          .setUserId(userId != null ? userId : "");

      if (roadmapId == null || roadmapId.isBlank() || userId == null || userId.isBlank()) {
        builder.setFound(false).setAllowed(false).setRoadmapOwnerId("");
      } else {
        Optional<RoadMap> roadMapOpt = roadMapRepository.findByIdAndIsDeletedFalse(roadmapId);
        if (roadMapOpt.isEmpty()) {
          builder.setFound(false).setAllowed(false).setRoadmapOwnerId("");
        } else {
          RoadMap roadMap = roadMapOpt.get();
          String ownerId = roadMap.getOwnerId() != null ? roadMap.getOwnerId() : "";
          boolean isOwner = userId.equals(roadMap.getOwnerId());
          boolean hasEditPermission = roadMap.getPermissions() != null && roadMap.getPermissions().stream()
              .anyMatch(p -> userId.equals(p.getUserId())
                  && (ERoadMapPermission.EDIT.equals(p.getPermission())
                  || ERoadMapPermission.OWNER.equals(p.getPermission())));
          builder.setFound(true)
              .setAllowed(isOwner || hasEditPermission)
              .setRoadmapOwnerId(ownerId);
        }
      }

      responseObserver.onNext(builder.build());
      responseObserver.onCompleted();
    } catch (Exception e) {
      log.error("Error in validateRoadmapStorageContext for roadmapId={} userId={}: {}",
          roadmapId, userId, e.getMessage(), e);
      responseObserver.onNext(ValidateRoadmapStorageContextResponse.newBuilder()
          .setRoadmapId(roadmapId != null ? roadmapId : "")
          .setUserId(userId != null ? userId : "")
          .setFound(false)
          .setAllowed(false)
          .setRoadmapOwnerId("")
          .build());
      responseObserver.onCompleted();
    }
  }

  @Override
  public void canAccessRoadmapFile(CanAccessRoadmapFileRequest request,
      StreamObserver<CanAccessRoadmapFileResponse> responseObserver) {
    try {
      String roadmapId = request.getRoadmapId();
      String fileId = request.getFileId();
      String userId = request.getUserId();
      RoadMap roadmap = roadmapId == null || roadmapId.isBlank() ? null
          : roadMapRepository.findByIdAndIsDeletedFalse(roadmapId).orElse(null);
      boolean inDraft = containsFile(mongo.findById(roadmapId, RoadmapDraft.class), fileId);
      boolean inPublished = containsFile(mongo.findById(roadmapId, RoadmapPublishedCurrent.class), fileId);
      boolean editor = roadmap != null && userId != null && !userId.isBlank()
          && (userId.equals(roadmap.getOwnerId()) || roadmap.getPermissions() != null
              && roadmap.getPermissions().stream().anyMatch(permission -> userId.equals(permission.getUserId())
                  && (ERoadMapPermission.EDIT.equals(permission.getPermission())
                      || ERoadMapPermission.OWNER.equals(permission.getPermission()))));
      boolean viewer = roadmap != null && userId != null && !userId.isBlank()
          && roadmap.getPermissions() != null && roadmap.getPermissions().stream()
              .anyMatch(permission -> userId.equals(permission.getUserId()));
      boolean publicPublished = inPublished && roadmap != null
          && EAccessStatusRoadmap.PUBLIC.equals(roadmap.getScope());
      boolean legacyReference = roadmap != null && roadmap.getResources() != null
          && roadmap.getResources().stream().anyMatch(resource -> fileId.equals(resource.getFileId()));
      var classResources = mongo.find(Query.query(Criteria.where("roadmapId").is(roadmapId).and("resource.fileId").is(fileId).and("active").is(true)), com.techmap.classes.ClassResourcePlacement.class);
      boolean classResourceReader = userId != null && !userId.isBlank() && classResources.stream().anyMatch(placement -> {
        var allocation = mongo.findById(placement.getAllocationId(), ClassRoadmapAllocation.class);
        var classroom = allocation == null ? null : mongo.findById(allocation.getClassId(), Classroom.class);
        return classroom != null && (userId.equals(classroom.getOwnerId()) ||
            com.techmap.classes.ClassAllocationAudience.includes(mongo, allocation, classroom, userId)
                && (allocation.getStartAt() == null || !java.time.Instant.now().isBefore(allocation.getStartAt())));
      });
      boolean allocatedLearner = inPublished && userId != null && !userId.isBlank()
          && mongo.find(Query.query(Criteria.where("roadmapId").is(roadmapId)), ClassRoadmapAllocation.class)
              .stream().anyMatch(allocation -> {
                Classroom classroom = mongo.findById(allocation.getClassId(), Classroom.class);
                return com.techmap.classes.ClassAllocationAudience.includes(mongo, allocation, classroom, userId)
                    && (allocation.getStartAt() == null || !java.time.Instant.now().isBefore(allocation.getStartAt()));
              });
      boolean evidenceReader = userId != null && !userId.isBlank()
          && mongo.find(Query.query(Criteria.where("roadmapId").is(roadmapId).and("fileIds").is(fileId)),
              AssignmentSubmission.class).stream().anyMatch(submission -> {
                if (userId.equals(submission.getStudentId())) return true;
                ClassRoadmapAllocation allocation = submission.getAllocationId() == null ? null
                    : mongo.findById(submission.getAllocationId(), ClassRoadmapAllocation.class);
                Classroom classroom = allocation == null ? null : mongo.findById(allocation.getClassId(), Classroom.class);
                return classroom != null && userId.equals(classroom.getOwnerId());
              });
      boolean allowed = (inDraft && editor) || (inPublished && (editor || viewer || publicPublished || allocatedLearner))
          || evidenceReader || classResourceReader;
      responseObserver.onNext(CanAccessRoadmapFileResponse.newBuilder().setAllowed(allowed)
          .setScope(evidenceReader ? "EVIDENCE" : inDraft ? "DRAFT" : inPublished ? "PUBLISHED"
              : !classResources.isEmpty() ? "ALLOCATION" : legacyReference ? "LEGACY" : "NONE").setVerified(true).build());
      responseObserver.onCompleted();
    } catch (Exception exception) {
      log.error("Failed roadmap file permission lookup: {}", exception.getMessage(), exception);
      responseObserver.onNext(CanAccessRoadmapFileResponse.newBuilder().setAllowed(false)
          .setScope("UNKNOWN").setVerified(false).build());
      responseObserver.onCompleted();
    }
  }

  @Override
  public void canAccessQuizAttemptFile(CanAccessQuizAttemptFileRequest request,
      StreamObserver<CanAccessRoadmapFileResponse> responseObserver) {
    boolean allowed = false;
    String attemptId = request.getAttemptId();
    String fileId = request.getFileId();
    String userId = request.getUserId();
    try {
      QuizAttempt attempt = mongo.findById(attemptId, QuizAttempt.class);
      if (attempt != null && !Boolean.TRUE.equals(attempt.getDeleted()) && userId != null && !userId.isBlank()
          && referencesQuizAttemptFile(attempt, fileId)) {
        Quiz quiz = attempt.getQuiz() != null ? attempt.getQuiz() : mongo.findById(attempt.getQuizId(), Quiz.class);
        boolean student = userId.equals(attempt.getStudentId());
        if (student && attempt.getAllocationId() != null && !attempt.getAllocationId().isBlank()) {
          try {
            String attemptRoadmapId = attempt.getRoadmapId();
            String quizId = quiz == null ? attempt.getQuizId() : quiz.getId();
            boolean attemptMatchesQuiz = matchesQuizAttemptContext(quiz, attempt, quizId, attemptRoadmapId);
            if (attemptRoadmapId == null || attemptRoadmapId.isBlank() || !attemptMatchesQuiz
                || attempt.getRoadmapVersionId() == null || attempt.getRoadmapVersionId().isBlank()) {
              student = false;
            } else {
              allocations.requireHistoricalLearnerVersion(attempt.getAllocationId(), attemptRoadmapId,
                  attempt.getRoadmapVersionId(), userId);
            }
          } catch (RuntimeException denied) { student = false; }
        }
        boolean teacher = quiz != null && userId.equals(quiz.getTeacherId());
        if (!teacher && quiz != null && quiz.getRoadmapId() != null) {
          RoadMap roadmap = roadMapRepository.findByIdAndIsDeletedFalse(quiz.getRoadmapId()).orElse(null);
          teacher = roadmap != null && (userId.equals(roadmap.getOwnerId()) || roadmap.getPermissions() != null
              && roadmap.getPermissions().stream().anyMatch(permission -> userId.equals(permission.getUserId())
                  && (ERoadMapPermission.EDIT.equals(permission.getPermission())
                      || ERoadMapPermission.OWNER.equals(permission.getPermission()))));
        }
        if (!teacher && attempt.getAllocationId() != null && !attempt.getAllocationId().isBlank()) {
          ClassRoadmapAllocation allocation = mongo.findById(attempt.getAllocationId(), ClassRoadmapAllocation.class);
          Classroom classroom = allocation == null ? null : mongo.findById(allocation.getClassId(), Classroom.class);
          teacher = classroom != null && userId.equals(classroom.getOwnerId());
        }
        allowed = student || teacher;
      }
      responseObserver.onNext(CanAccessRoadmapFileResponse.newBuilder().setAllowed(allowed)
          .setScope(allowed ? "QUIZ_ATTEMPT" : "NONE").setVerified(true).build());
      responseObserver.onCompleted();
    } catch (Exception failure) {
      log.warn("Quiz attempt file access check failed closed for attemptId={}: {}", attemptId, failure.getMessage());
      responseObserver.onNext(CanAccessRoadmapFileResponse.newBuilder().setAllowed(false)
          .setScope("UNKNOWN").setVerified(false).build());
      responseObserver.onCompleted();
    }
  }

  private boolean matchesQuizAttemptContext(Quiz quiz, QuizAttempt attempt, String quizId, String roadmapId) {
    if (quizId == null || !quizId.equals(attempt.getAssetId()) || !quizId.equals(attempt.getQuizId())) return false;
    if (quiz != null && quiz.getRoadmapId() != null && !quiz.getRoadmapId().isBlank()) {
      return roadmapId.equals(quiz.getRoadmapId());
    }

    // A class-only Quiz has no roadmapId; its saved placement is the context proof for the attempt.
    if (attempt.getPlacementId() == null || attempt.getPlacementId().isBlank()) return false;
    ClassActivityPlacement placement = mongo.findById(attempt.getPlacementId(), ClassActivityPlacement.class);
    if (placement == null || !attempt.getAllocationId().equals(placement.getAllocationId())
        || !roadmapId.equals(placement.getRoadmapId())
        || !java.util.Objects.equals(attempt.getLogicalActivityId(), placement.getLogicalActivityId())
        || placement.getAssetType() != com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ) {
      return false;
    }
    if (quizId.equals(placement.getAssetId())) return true;
    return placement.getEvents() != null && placement.getEvents().stream()
        .anyMatch(event -> quizId.equals(event.getOldAssetId()));
  }

  @Override
  public void isLearningFileReferenced(FileReferenceRequest request, StreamObserver<FileReferenceResponse> responseObserver) {
    try {
      String fileId = request.getFileId();
      String escaped = java.util.regex.Pattern.quote("/file/" + fileId);
      String expression = ".*" + escaped + "(?:/|\\?|$).*";
      var pattern = java.util.regex.Pattern.compile(expression);
      boolean referenced = mongo.exists(Query.query(Criteria.where("image_url").regex(pattern)), Question.class)
          || mongo.exists(Query.query(Criteria.where("options.image_url").regex(pattern)), Question.class)
          || mongo.exists(Query.query(Criteria.where("questions.image_url").regex(pattern)), Quiz.class)
          || mongo.exists(Query.query(Criteria.where("questions.options.image_url").regex(pattern)), Quiz.class)
          || mongo.exists(Query.query(Criteria.where("quiz.questions.image_url").regex(pattern)), QuizAttempt.class)
          || mongo.exists(Query.query(Criteria.where("quiz.questions.options.image_url").regex(pattern)), QuizAttempt.class)
          || mongo.exists(Query.query(Criteria.where("content_snapshot_json").regex(pattern)), QuizAttempt.class);
      responseObserver.onNext(FileReferenceResponse.newBuilder().setReferenced(referenced).setVerified(true).build());
      responseObserver.onCompleted();
    } catch (Exception failure) {
      log.warn("Quiz illustration reference check failed closed: {}", failure.getMessage());
      responseObserver.onNext(FileReferenceResponse.newBuilder().setReferenced(true).setVerified(false).build());
      responseObserver.onCompleted();
    }
  }

  @Override
  public void canAccessCommunityFile(CanAccessCommunityFileRequest request,
      StreamObserver<CanAccessRoadmapFileResponse> responseObserver) {
    try {
      if (communityFiles == null) throw new IllegalStateException("Community file access is not available");
      boolean allowed = communityFiles.canAccess(request.getFileId(), request.getUserId(), request.getModerator());
      responseObserver.onNext(CanAccessRoadmapFileResponse.newBuilder()
          .setAllowed(allowed).setScope(allowed ? "COMMUNITY" : "").setVerified(true).build());
    } catch (Exception failure) {
      // Storage must deny when this check could not be completed.
      log.warn("Community file access check failed closed: {}", failure.getMessage());
      responseObserver.onNext(CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setVerified(false).build());
    }
    responseObserver.onCompleted();
  }

  private boolean referencesQuizAttemptFile(QuizAttempt attempt, String fileId) {
    if (fileId == null || fileId.isBlank()) return false;
    Quiz snapshot = attempt.getQuiz();
    if (snapshot == null && attempt.getContentSnapshotJson() != null) {
      try { snapshot = objectMapper.readValue(attempt.getContentSnapshotJson(), Quiz.class); }
      catch (Exception ignored) { return false; }
    }
    if (snapshot == null || snapshot.getQuestions() == null) return false;
    return snapshot.getQuestions().stream().anyMatch(question -> referencesQuestionFile(question, fileId));
  }

  private boolean referencesQuestionFile(Question question, String fileId) {
    if (question == null) return false;
    if (containsFileId(question.getImageUrl(), fileId)) return true;
    return question.getOptions() != null && question.getOptions().stream()
        .filter(option -> !Boolean.TRUE.equals(option.getDeleted()))
        .map(Option::getImageUrl).anyMatch(url -> containsFileId(url, fileId));
  }

  private boolean containsFileId(String url, String fileId) {
    return url != null && url.matches(".*\\Q/file/" + fileId + "\\E(?:/|\\?|$).*");
  }

  private boolean containsFile(RoadmapDraft draft, String fileId) {
    return draft != null && containsFile(draft.getNodes(), fileId);
  }

  private boolean containsFile(RoadmapPublishedCurrent published, String fileId) {
    return published != null && containsFile(published.getNodes(), fileId);
  }

  private boolean containsFile(List<Node> nodes, String fileId) {
    return fileId != null && nodes != null && nodes.stream().filter(node -> node.getResources() != null)
        .flatMap(node -> node.getResources().stream()).map(ResourceNode::getFileId).anyMatch(fileId::equals);
  }
}
