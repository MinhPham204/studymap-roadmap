package com.techmap.classes;

import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.roadmap.enums.ENodeStatus;
import com.techmap.roadmap.enums.ENodeType;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ClassesProgressService {
    private final MongoTemplate mongo;
    private final RoadmapVersionService versions;

    public record Progress(String scope, long completed, long total, Instant calculatedAt, String status) {
        public Progress(String scope, long completed, long total, Instant calculatedAt) {
            this(scope, completed, total, calculatedAt, "AVAILABLE");
        }
    }
    private record EvidenceKey(String allocationId, String roadmapId, String versionId, String studentId) {}

    public Map<String, Progress> overview(String userId) {
        Instant now = Instant.now();
        var access = new Criteria().orOperator(Criteria.where("ownerId").is(userId),
                Criteria.where("students.userId").is(userId));
        var classes = mongo.find(Query.query(access), Classroom.class);
        if (classes.isEmpty()) return Map.of();
        var classIds = classes.stream().map(Classroom::getId).toList();
        var assigned = mongo.find(Query.query(Criteria.where("classId").in(classIds)), ClassRoadmapAllocation.class);
        var allocationIds = assigned.stream().map(ClassRoadmapAllocation::getId).toList();
        Map<EvidenceKey, Set<String>> done = new HashMap<>();
        if (!allocationIds.isEmpty()) {
            var query = Query.query(Criteria.where("allocationId").in(allocationIds)
                    .and("trackingStatus").is(ENodeStatus.DONE));
            query.fields().include("allocationId", "roadmapId", "roadmapVersionId", "userId", "nodeId");
            for (var item : mongo.find(query, NodeProgressTracking.class)) {
                var key = new EvidenceKey(item.getAllocationId(), item.getRoadmapId(), item.getRoadmapVersionId(), item.getUserId());
                done.computeIfAbsent(key, ignored -> new HashSet<>()).add(item.getNodeId());
            }
        }
        Map<String, Optional<Set<String>>> topics = new HashMap<>();
        Map<String, Progress> result = new LinkedHashMap<>();
        for (var classroom : classes) {
            boolean owner = Objects.equals(classroom.getOwnerId(), userId);
            long completed = 0;
            long total = 0;
            boolean unavailable = false;
            for (var allocation : assigned) {
                if (!classroom.getId().equals(allocation.getClassId())
                        || allocation.getStartAt() != null && allocation.getStartAt().isAfter(now)) continue;
                var learners = ClassAllocationAudience.recipients(mongo, allocation, classroom).stream()
                        .filter(student -> owner || student.userId().equals(userId)).toList();
                if (learners.isEmpty()) continue;
                var nodeIds = topics.computeIfAbsent(allocation.getRoadmapId(), this::learningTopics);
                if (nodeIds.isEmpty()) { unavailable = true; break; }
                for (var learner : learners) {
                    total += nodeIds.get().size();
                    var key = new EvidenceKey(allocation.getId(), allocation.getRoadmapId(),
                            allocation.getRoadmapVersionId(), learner.userId());
                    completed += done.getOrDefault(key, Set.of()).stream().filter(nodeIds.get()::contains).count();
                }
            }
            if (unavailable) result.put(classroom.getId(), new Progress(owner ? "CLASS" : "PERSONAL", 0, 0, now, "UNAVAILABLE"));
            else if (total > 0) result.put(classroom.getId(), new Progress(owner ? "CLASS" : "PERSONAL", completed, total, now, "AVAILABLE"));
        }
        return result;
    }

    private Optional<Set<String>> learningTopics(String roadmapId) {
        try {
            var published = versions.getCurrent(roadmapId);
            Set<String> ids = new HashSet<>();
            if (published.nodes() != null) for (var node : published.nodes()) {
                if (node.getNodeType() == ENodeType.TOPIC_NODE && node.getNodeId() != null) ids.add(node.getNodeId());
            }
            return Optional.of(ids);
        } catch (AppException exception) {
            if (exception.getErrorCode() == ErrorCode.ROADMAP_VERSION_NOT_FOUND) return Optional.empty();
            throw exception;
        }
    }
}
