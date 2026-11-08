package com.techmap.roadmap.grpc.server;

import com.memap.grpc.roadmap.*;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.Classroom;
import com.techmap.learning.entity.AssignmentSubmission;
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
      boolean allocatedLearner = inPublished && userId != null && !userId.isBlank()
          && mongo.find(Query.query(Criteria.where("roadmapId").is(roadmapId)), ClassRoadmapAllocation.class)
              .stream().anyMatch(allocation -> {
                Classroom classroom = mongo.findById(allocation.getClassId(), Classroom.class);
                return classroom != null && classroom.getStudents() != null
                    && classroom.getStudents().stream().anyMatch(student -> userId.equals(student.userId()));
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
          || evidenceReader;
      responseObserver.onNext(CanAccessRoadmapFileResponse.newBuilder().setAllowed(allowed)
          .setScope(evidenceReader ? "EVIDENCE" : inDraft ? "DRAFT" : inPublished ? "PUBLISHED"
              : legacyReference ? "LEGACY" : "NONE").setVerified(true).build());
      responseObserver.onCompleted();
    } catch (Exception exception) {
      log.error("Failed roadmap file permission lookup: {}", exception.getMessage(), exception);
      responseObserver.onNext(CanAccessRoadmapFileResponse.newBuilder().setAllowed(false)
          .setScope("UNKNOWN").setVerified(false).build());
      responseObserver.onCompleted();
    }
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
