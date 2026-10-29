package com.techmap.classes;

import com.techmap.roadmap.entity.RoadmapPublishEvent;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class ClassRoadmapChangeService {
    private final MongoTemplate mongo;
    private final ClassRoadmapAllocationService allocations;

    public List<ChangeHistoryItem> forTeacher(String classId, String allocationId, String teacherId) {
        return list(classId, allocations.requireTeacherAllocation(allocationId, teacherId));
    }

    public List<ChangeHistoryItem> forLearner(String classId, String allocationId, String learnerId) {
        return list(classId, allocations.requireLearnerAllocation(allocationId, learnerId));
    }

    private List<ChangeHistoryItem> list(String classId, ClassRoadmapAllocation allocation) {
        if (!Objects.equals(classId, allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        Query query = Query.query(Criteria.where("roadmapId").is(allocation.getRoadmapId())
                .orOperator(Criteria.where("affectedAllocationIds").is(null),
                        Criteria.where("affectedAllocationIds").is(List.of()),
                        Criteria.where("affectedAllocationIds").is(allocation.getId())))
                .with(Sort.by(Sort.Direction.DESC, "createdAt"));
        return mongo.find(query, RoadmapPublishEvent.class).stream()
                .map(event -> new ChangeHistoryItem(event.getId(), event.getPublishedEventId(), event.getCreatedAt(),
                        event.getDeliveryStatus(), safeChanges(event.getChanges())))
                .toList();
    }

    private List<ChangeItem> safeChanges(List<RoadmapPublishEvent.Change> changes) {
        if (changes == null) return List.of();
        return changes.stream().map(change -> new ChangeItem(change.getType(), change.getTitleBefore(),
                change.getTitleAfter())).toList();
    }

    public record ChangeHistoryItem(String eventId, String publishedEventId, Instant createdAt,
                                    String deliveryStatus, List<ChangeItem> changes) { }
    public record ChangeItem(String type, String titleBefore, String titleAfter) { }
}
