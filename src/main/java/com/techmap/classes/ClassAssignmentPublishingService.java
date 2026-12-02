package com.techmap.classes;

import com.techmap.learning.entity.Assignment;
import com.techmap.learning.enums.EAssignmentType;
import com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType;
import com.techmap.roadmap.entity.RoadmapActivityAttachment.Scope;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ClassAssignmentPublishingService {
    private final MongoTemplate mongo;
    private final ClassRoadmapAllocationService allocations;
    private final ClassActivityPlacementService placements;
    private final RoadmapVersionService versions;

    public record Content(@Size(max = 200) String title, @Size(max = 2000) String description,
                          EAssignmentType type, Instant deadlineAt) {
        public Content {
            if (deadlineAt != null) deadlineAt = deadlineAt.truncatedTo(ChronoUnit.MILLIS);
        }
    }
    public record SaveRequest(UUID draftId, Long revision, @Valid @NotNull Content content) {}
    public record PublishRequest(@NotNull UUID requestId, UUID draftId, Long revision,
                                 @Valid @NotNull Content content) {}
    public record Destination(String className, String roadmapId, String roadmapName, String audience) {}
    public record Workspace(Destination destination, List<Draft> drafts) {}
    public record Publication(String assignmentId, String allocationId, String logicalActivityId, Instant effectiveDeadlineAt) {}

    @Document("ClassAssignmentDraft")
    public record Draft(@Id String id, String allocationId, String ownerId, long revision,
                        Content content, Instant updatedAt, String assignmentId) {}

    @Document("ClassAssignmentPublication")
    record Receipt(@Id String id, String ownerId, String fingerprint, Publication publication) {}

    public Workspace workspace(String classId, String allocationId, String teacherId) {
        var allocation = requireDestination(classId, allocationId, teacherId);
        var classroom = mongo.findById(classId, Classroom.class);
        if (classroom == null) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        var destination = new Destination(classroom.getName(), allocation.getRoadmapId(),
                versions.getCurrent(allocation.getRoadmapId()).name(), audience(allocation));
        var drafts = mongo.find(Query.query(openDrafts(allocationId, teacherId))
                .with(org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "updatedAt")), Draft.class);
        return new Workspace(destination, drafts);
    }

    public Draft save(String classId, String allocationId, SaveRequest request, String teacherId) {
        var allocation = requireDestination(classId, allocationId, teacherId);
        versions.getCurrent(allocation.getRoadmapId());
        audience(allocation);
        if (request.draftId() == null) {
            if (request.revision() != null) throw invalid();
            return mongo.insert(new Draft(UUID.randomUUID().toString(), allocationId, teacherId, 0,
                    request.content(), Instant.now().truncatedTo(ChronoUnit.MILLIS), null));
        }
        Draft draft = requireDraft(allocationId, request.draftId(), request.revision(), teacherId);
        var saved = mongo.findAndModify(draftRevision(draft),
                new Update().set("content", request.content()).set("updatedAt", Instant.now()).inc("revision", 1),
                org.springframework.data.mongodb.core.FindAndModifyOptions.options().returnNew(true), Draft.class);
        if (saved == null) throw conflict();
        return saved;
    }

    @Transactional(transactionManager = "mongoTransactionManager")
    public Publication publish(String classId, String allocationId, PublishRequest request, String teacherId) {
        var allocation = requireDestination(classId, allocationId, teacherId);
        String receiptId = allocationId + ":" + request.requestId();
        String fingerprint = fingerprint(request);
        var receipt = mongo.findById(receiptId, Receipt.class);
        if (receipt != null) {
            if (!receipt.ownerId().equals(teacherId) || !receipt.fingerprint().equals(fingerprint)) throw conflict();
            return receipt.publication();
        }
        versions.getCurrent(allocation.getRoadmapId());
        audience(allocation);
        var content = request.content();
        if (content.title() == null || content.title().isBlank() || content.type() == null) throw invalid();
        if (content.deadlineAt() != null && (allocation.getStartAt() != null
                && content.deadlineAt().isBefore(allocation.getStartAt())
                || allocation.getActivityDeadlines() != null && allocation.getActivityDeadlines().size() >= 1000)) throw invalid();
        var draft = request.draftId() == null ? null : requireDraft(allocationId, request.draftId(), request.revision(), teacherId);
        if (draft == null && request.revision() != null) throw invalid();

        var assignment = mongo.insert(Assignment.builder().title(content.title().trim())
                .description(Objects.toString(content.description(), "").trim()).type(content.type())
                .teacherId(teacherId).visible(true).classOnly(true).libraryListed(false).build());
        var placement = placements.place(classId, allocationId, new ClassActivityPlacementRequest(
                request.requestId().toString(), Scope.ROADMAP, null, AssetType.ASSIGNMENT, assignment.getId(), 0), teacherId);
        if (content.deadlineAt() != null) {
            var written = mongo.updateFirst(Query.query(Criteria.where("_id").is(allocationId)
                            .and("classId").is(classId).and("updatedAt").is(allocation.getUpdatedAt())),
                    new Update().set("activityDeadlines." + placement.getLogicalActivityId(), content.deadlineAt())
                            .set("updatedAt", Instant.now()), ClassRoadmapAllocation.class);
            if (written.getMatchedCount() != 1) throw conflict();
        }
        if (draft != null && mongo.updateFirst(draftRevision(draft), new Update()
                .set("assignmentId", assignment.getId()).set("updatedAt", Instant.now()).inc("revision", 1),
                Draft.class).getMatchedCount() != 1) throw conflict();
        var publication = new Publication(assignment.getId(), allocationId, placement.getLogicalActivityId(),
                content.deadlineAt() != null ? content.deadlineAt() : allocation.getDeadlineAt());
        mongo.insert(new Receipt(receiptId, teacherId, fingerprint, publication));
        return publication;
    }

    private ClassRoadmapAllocation requireDestination(String classId, String allocationId, String teacherId) {
        var allocation = allocations.requireTeacherAllocation(allocationId, teacherId);
        if (!Objects.equals(classId, allocation.getClassId()))
            throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        return allocation;
    }

    private String audience(ClassRoadmapAllocation allocation) {
        if (allocation.getGroupId() == null) return "Whole class";
        var group = mongo.findById(allocation.getGroupId(), ClassGroup.class);
        if (group == null || !Objects.equals(group.getClassId(), allocation.getClassId()))
            throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        return group.getName();
    }

    private Draft requireDraft(String allocationId, UUID draftId, Long revision, String teacherId) {
        var draft = mongo.findOne(Query.query(openDrafts(allocationId, teacherId).and("_id").is(draftId.toString())), Draft.class);
        if (draft == null) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        if (revision == null || revision != draft.revision()) throw conflict();
        return draft;
    }

    private static Criteria openDrafts(String allocationId, String ownerId) {
        return Criteria.where("allocationId").is(allocationId).and("ownerId").is(ownerId).and("assignmentId").is(null);
    }

    private static String fingerprint(PublishRequest request) {
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            for (Object value : new Object[] { request.draftId(), request.revision(), request.content().title(),
                    request.content().description(), request.content().type(), request.content().deadlineAt() }) {
                byte[] bytes = Objects.toString(value, "").getBytes(java.nio.charset.StandardCharsets.UTF_8);
                digest.update(java.nio.ByteBuffer.allocate(Integer.BYTES).putInt(value == null ? -1 : bytes.length).array());
                digest.update(bytes);
            }
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static Query draftRevision(Draft draft) {
        return Query.query(openDrafts(draft.allocationId(), draft.ownerId())
                .and("_id").is(draft.id()).and("revision").is(draft.revision()));
    }

    private static AppException conflict() {
        return new AppException(ErrorCode.CLASS_ALLOCATION_CONFLICT);
    }

    private static AppException invalid() {
        return new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
    }
}
