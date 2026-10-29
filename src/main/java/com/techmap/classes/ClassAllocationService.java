package com.techmap.classes;

import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.*;
import static com.techmap.classes.AllocationDtos.*;

@Service
@RequiredArgsConstructor
public class ClassAllocationService {
    private final MongoTemplate mongo;
    private final ClassService classes;
    private final ClassGroupService groups;
    private final PublishedVersionService versions;
    private final ClassAnnouncementService announcements;

    public List<AssignedRoadmap> assignedRoadmaps(String userId) {
        var result = new ArrayList<AssignedRoadmap>();
        for (var classroom : classes.list(userId)) {
            if (classroom.owner()) continue;
            for (var allocation : list(classroom.classId(), userId)) {
                result.add(new AssignedRoadmap(allocation.classId(), allocation.allocationId(),
                        allocation.roadmapId(), allocation.versionId(), classroom.name(), allocation.name(),
                        allocation.schedule(), allocation.started()));
            }
        }
        return result;
    }

    public AllocationResponse create(String classId, CreateRequest request, String userId) {
        owner(classId, userId);
        if (request == null || request.completionRequirements() == null
                || request.completionRequirements().isBlank() || request.completionRequirements().length() > 5000) invalid();
        if (request.groupId() != null) requireGroup(classId, request.groupId(), userId);
        var v = versions.forAllocation(request.roadmapId(), request.versionId(), userId);
        validateContents(v, request.contentKeys()); validateSchedule(v, request.schedule());
        var a = new ClassAllocation();
        a.setId(UUID.randomUUID().toString()); a.setClassId(classId); a.setRoadmapId(v.getRoadmapId());
        a.setVersionId(v.getId()); a.setGroupId(request.groupId()); a.setContentKeys(List.copyOf(request.contentKeys()));
        a.getVersionContents().put(v.getId(), List.copyOf(request.contentKeys()));
        a.setCompletionRequirements(request.completionRequirements().trim()); a.setSchedule(request.schedule());
        a.setCreatedAt(Instant.now());
        notice(a, "Nội dung học mới", "Giáo viên đã giao nội dung học cho lớp/nhóm.", userId);
        var saved = mongo.insert(a); deliver(saved, userId);
        return response(saved, true);
    }

    public List<AllocationResponse> list(String classId, String userId) {
        var c = classes.detail(classId, userId);
        return mongo.find(Query.query(Criteria.where("classId").is(classId)), ClassAllocation.class).stream()
                .filter(a -> c.owner() || allowedGroup(a, userId))
                .map(a -> response(a, c.owner())).toList();
    }

    public AllocationResponse detail(String classId, String allocationId, String userId) {
        var a = access(classId, allocationId, userId, false);
        return response(a, classes.detail(classId, userId).owner());
    }

    public AllocationResponse switchVersion(String classId, String allocationId, SwitchRequest request, String userId) {
        owner(classId, userId);
        var a = require(classId, allocationId);
        if (request == null) invalid();
        revision(a, request.revision());
        var v = versions.forAllocation(a.getRoadmapId(), request.versionId(), userId);
        validateContents(v, request.contentKeys()); validateSchedule(v, a.getSchedule());
        a.setVersionId(v.getId()); a.setContentKeys(List.copyOf(request.contentKeys()));
        var assigned = new java.util.LinkedHashSet<>(a.getVersionContents().getOrDefault(v.getId(), List.of()));
        assigned.addAll(request.contentKeys()); a.getVersionContents().put(v.getId(), List.copyOf(assigned));
        // Evidence stays keyed by allocation/version; never rewrite historical attempts on switch.
        notice(a, "Thay đổi phiên bản", "Giáo viên đã chủ động chuyển phiên bản đang giao; kết quả cũ được giữ riêng.", userId);
        var saved = mongo.save(a); deliver(saved, userId);
        return response(saved, true);
    }

    public AllocationResponse schedule(String classId, String allocationId, ScheduleRequest request, String userId) {
        owner(classId, userId);
        var a = require(classId, allocationId);
        if (request == null) invalid();
        revision(a, request.revision()); validateSchedule(versions.require(a.getVersionId()), request.schedule());
        a.setSchedule(request.schedule());
        notice(a, "Thay đổi lịch học", "Giáo viên đã cập nhật ngày bắt đầu hoặc hạn học. Mở lần giao để xem lịch hiện tại.", userId);
        var saved = mongo.save(a); deliver(saved, userId);
        return response(saved, true);
    }

    public void retryNotifications(String classId, String allocationId, String userId) {
        owner(classId, userId); deliver(require(classId, allocationId), userId);
    }

    private void notice(ClassAllocation a, String title, String body, String userId) {
        var c = classes.detail(a.getClassId(), userId);
        var recipients = a.getGroupId() == null ? c.students() : groups.list(a.getClassId(), userId).stream()
                .filter(g -> g.groupId().equals(a.getGroupId())).findFirst()
                .orElseThrow(() -> new AppException(ErrorCode.CLASS_GROUP_NOT_FOUND)).members();
        a.getNotices().add(new ClassAllocation.Notice(UUID.randomUUID().toString(), title, body, Instant.now(), recipients));
    }

    private void deliver(ClassAllocation a, String userId) {
        // Outbox is saved atomically with allocation. A failed dispatch can always be retried.
        for (var notice : a.getNotices()) {
            try { announcements.allocationNotice(a, notice, userId); }
            catch (org.springframework.dao.DataAccessException unavailable) { break; }
        }
    }

    public ClassAllocation access(String classId, String allocationId, String userId, boolean requireStarted) {
        var c = classes.detail(classId, userId);
        var a = require(classId, allocationId);
        if (!c.owner() && !allowedGroup(a, userId)) throw new AppException(ErrorCode.FORBIDDEN);
        if (requireStarted && !c.owner() && Instant.now().isBefore(a.getSchedule().startsAt()))
            throw new AppException(ErrorCode.ALLOCATION_NOT_STARTED);
        return a;
    }

    public Instant effectiveDeadline(ClassAllocation a, String nodeId) {
        return a.getSchedule().nodeDeadlines().getOrDefault(nodeId == null ? "" : nodeId, a.getSchedule().deadline());
    }

    private boolean allowedGroup(ClassAllocation a, String userId) {
        return a.getGroupId() == null || groups.list(a.getClassId(), userId).stream()
                .anyMatch(g -> g.groupId().equals(a.getGroupId()));
    }

    private void requireGroup(String classId, String groupId, String userId) {
        if (groups.list(classId, userId).stream().noneMatch(g -> g.groupId().equals(groupId)))
            throw new AppException(ErrorCode.CLASS_GROUP_NOT_FOUND);
    }

    private ClassAllocation require(String classId, String id) {
        var a = id == null ? null : mongo.findById(id, ClassAllocation.class);
        if (a == null || !Objects.equals(a.getClassId(), classId)) throw new AppException(ErrorCode.ALLOCATION_NOT_FOUND);
        return a;
    }

    private void owner(String classId, String userId) {
        if (!classes.detail(classId, userId).owner()) throw new AppException(ErrorCode.FORBIDDEN);
    }

    private void revision(ClassAllocation a, long revision) {
        if (!Objects.equals(a.getRevision(), revision)) throw new AppException(ErrorCode.ALLOCATION_CONFLICT);
    }

    private void validateContents(PublishedVersion v, List<String> keys) {
        if (keys == null || keys.size() > 500 || new HashSet<>(keys).size() != keys.size()) invalid();
        var available = versions.contents(v).stream().map(PublishedVersionService::key).toList();
        if (!available.containsAll(keys)) invalid();
    }

    private void validateSchedule(PublishedVersion v, Schedule s) {
        if (s == null || s.startsAt() == null || s.nodeDeadlines() == null || s.nodeDeadlines().size() > 1000) invalid();
        if (s.deadline() != null && s.deadline().isBefore(s.startsAt())) invalid();
        var nodes = v.getNodes().stream().map(com.techmap.roadmap.entity.Node::getNodeId).toList();
        s.nodeDeadlines().forEach((nodeId, deadline) -> {
            if (!nodes.contains(nodeId) || deadline == null || deadline.isBefore(s.startsAt())) invalid();
        });
    }

    private AllocationResponse response(ClassAllocation a, boolean owner) {
        var v = versions.require(a.getVersionId());
        boolean started = !Instant.now().isBefore(a.getSchedule().startsAt());
        var contents = versions.contents(v).stream().filter(c -> a.getContentKeys().contains(PublishedVersionService.key(c))).toList();
        return new AllocationResponse(a.getId(), a.getClassId(), a.getRoadmapId(), a.getVersionId(), a.getGroupId(),
                v.getName(), contents, a.getCompletionRequirements(), a.getSchedule(), a.getRevision(), started,
                a.getSchedule().deadline() != null && Instant.now().isAfter(a.getSchedule().deadline()),
                owner || started ? v.getNodes() : List.of(), owner || started ? v.getEdges() : List.of());
    }

    private void invalid() { throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID); }
}
