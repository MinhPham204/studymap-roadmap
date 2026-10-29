package com.techmap.classes;

import com.techmap.roadmap.enums.ENodeType;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.regex.Pattern;
import static com.techmap.classes.StudyPlan.*;

@Service
@RequiredArgsConstructor
public class StudyPlanService {
    private final MongoTemplate mongo;
    private final ClassAllocationService allocations;
    private final PublishedVersionService versions;
    private final ClassService classes;

    public StudyPlan get(String classId, String allocationId, String versionId, String userId) {
        var a = allocations.access(classId, allocationId, userId, true);
        if (!a.getVersionContents().containsKey(versionId)) denied();
        return resolve(a, versionId);
    }

    public StudyPlan resolve(ClassAllocation a, String versionId) {
        var plan = mongo.findById(a.getId() + ":" + versionId, StudyPlan.class);
        if (plan != null) return plan;
        plan = new StudyPlan(); plan.setId(a.getId() + ":" + versionId); plan.setClassId(a.getClassId());
        plan.setAllocationId(a.getId()); plan.setVersionId(versionId); plan.setActivities(candidates(a, versionId));
        return plan;
    }

    public StudyPlan save(String classId, String allocationId, String versionId, SaveRequest request, String userId) {
        if (!classes.detail(classId, userId).owner()) denied();
        var a = allocations.access(classId, allocationId, userId, false);
        if (!a.getVersionId().equals(versionId)) denied();
        var plan = resolve(a, versionId);
        if (request == null || request.activities() == null || !Objects.equals(plan.getRevision(), request.revision()))
            throw new AppException(ErrorCode.ALLOCATION_CONFLICT);
        var candidates = candidates(a, versionId);
        if (request.activities().size() != candidates.size()) invalid();
        var nodes = versions.require(versionId).getNodes().stream().filter(n -> n.getNodeType() != ENodeType.NO_TOPIC_NODE)
                .map(com.techmap.roadmap.entity.Node::getNodeId).toList();
        var submitted = new HashSet<String>();
        for (var activity : request.activities()) {
            if (activity == null || !submitted.add(activity.key())) invalid();
            var source = candidates.stream().filter(c -> c.key().equals(activity.key())).findFirst().orElseThrow(() -> new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID));
            boolean classifyResource = source.key().startsWith("RESOURCE:") && source.kind().equals("UNCLASSIFIED");
            boolean assignNode = source.kind().equals("ASSIGNMENT")
                    || (Set.of("QUIZ", "FLASHCARD").contains(source.kind())
                    && (source.nodeId() == null || source.nodeId().isBlank()));
            if ((!classifyResource && !Objects.equals(source.kind(), activity.kind()))
                    || (classifyResource && !Set.of("DOCUMENT", "VIDEO").contains(activity.kind())) || !Objects.equals(source.url(), activity.url())
                    || !Objects.equals(source.title(), activity.title()) || (!assignNode && !Objects.equals(source.nodeId(), activity.nodeId()))) invalid();
            if (activity.required() && !nodes.contains(activity.nodeId())) invalid();
            if (activity.nodeId() != null && !nodes.contains(activity.nodeId())) invalid();
            if (activity.url() != null && !activity.url().matches("(?i)^https?://.+")) invalid();
            if (activity.kind().equals("VIDEO") && (!Double.isFinite(activity.durationSeconds()) || activity.durationSeconds() <= 0)) invalid();
            if (activity.quizIds() == null || new HashSet<>(activity.quizIds()).size() != activity.quizIds().size()) invalid();
            for (String quiz : activity.quizIds()) if (candidates.stream().noneMatch(c -> c.kind().equals("QUIZ") && c.key().equals(quiz))) invalid();
            if (activity.kind().equals("VIDEO") && !activity.required() && request.activities().stream()
                    .anyMatch(q -> q.required() && activity.quizIds().contains(q.key()))) invalid();
            if (!activity.kind().equals("VIDEO") && !activity.quizIds().isEmpty()) invalid();
        }
        plan.setActivities(List.copyOf(request.activities())); plan.setConfigured(true);
        plan.setConfiguredAt(java.time.Instant.now());
        return mongo.save(plan);
    }

    private List<Activity> candidates(ClassAllocation a, String versionId) {
        var v = versions.require(versionId); var result = new ArrayList<Activity>();
        var selected = a.getVersionContents().getOrDefault(versionId, List.of());
        versions.contents(v).stream().filter(c -> selected.contains(PublishedVersionService.key(c))).forEach(c ->
                result.add(new Activity(PublishedVersionService.key(c), c.kind(), c.nodeId(), c.title(), null, false, 0, List.of())));
        for (var n : v.getNodes()) {
            if (n.getNodeType() == ENodeType.NO_TOPIC_NODE) continue;
            if (n.getContent() != null && !n.getContent().isBlank())
                result.add(new Activity("LESSON:" + n.getNodeId(), "DOCUMENT", n.getNodeId(), n.getLabel(), null, false, 0, List.of()));
            if (n.getResources() != null) for (int i = 0; i < n.getResources().size(); i++) {
                var r = n.getResources().get(i);
                boolean video = r.getUrl() != null && (r.getUrl().matches("(?i).+\\.(mp4|webm|ogg)(\\?.*)?$") || r.getUrl().matches("(?i)^https?://(www\\.)?(youtube\\.com|youtu\\.be|youtube-nocookie\\.com)/.+"));
                var quizzes = video ? result.stream().filter(c -> c.kind().equals("QUIZ") && Objects.equals(c.nodeId(), n.getNodeId())).map(Activity::key).toList() : List.<String>of();
                result.add(new Activity("RESOURCE:" + n.getNodeId() + ":" + i, video ? "VIDEO" : "UNCLASSIFIED", n.getNodeId(), r.getTitle(), r.getUrl(), false, 0, quizzes));
            }
            // Existing editor stores uploaded HTML5 media in node HTML. Keep source URLs from its immutable snapshot.
            var pattern = Pattern.compile("(?i)<video\\b[^>]*\\bsrc\\s*=\\s*(['\"])(.*?)\\1");
            var matcher = pattern.matcher(Objects.requireNonNullElse(n.getContent(), "")); int index = 0;
            while (matcher.find()) {
                var quizzes = result.stream().filter(c -> c.kind().equals("QUIZ") && Objects.equals(c.nodeId(), n.getNodeId())).map(Activity::key).toList();
                result.add(new Activity("VIDEO:" + n.getNodeId() + ":" + index++, "VIDEO", n.getNodeId(), n.getLabel() + " — video", matcher.group(2), false, 0, quizzes));
            }
            var embeds = Pattern.compile("(?i)<iframe\\b[^>]*\\bsrc\\s*=\\s*(['\"])(https?://(?:www\\.)?(?:youtube\\.com|youtube-nocookie\\.com)/embed/.*?)\\1").matcher(Objects.requireNonNullElse(n.getContent(), ""));
            while (embeds.find()) {
                var quizzes = result.stream().filter(c -> c.kind().equals("QUIZ") && Objects.equals(c.nodeId(), n.getNodeId())).map(Activity::key).toList();
                result.add(new Activity("VIDEO:" + n.getNodeId() + ":" + index++, "VIDEO", n.getNodeId(), n.getLabel() + " — video", embeds.group(2), false, 0, quizzes));
            }
        }
        return result;
    }
    private void invalid() { throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID); }
    private void denied() { throw new AppException(ErrorCode.FORBIDDEN); }
}
