package com.techmap.learning.knowledgecheck;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.exception.AppException;
import com.techmap.learning.exception.ErrorCode;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import java.util.Objects;
import org.springframework.stereotype.Component;

/** Added access checks apply only to the new published AI artifacts; legacy semantics are preserved. */
@Component
public class AiPublicationAccess {
    private final RoadMapRepository roadmaps;
    public AiPublicationAccess(RoadMapRepository roadmaps) { this.roadmaps = roadmaps; }
    public void check(Quiz quiz, String userId) {
        if (quiz.getKnowledgeCheckPublicationId() == null) return;
        var roadmap = roadmaps.findByIdAndIsDeletedFalse(quiz.getRoadmapId())
                .orElseThrow(() -> new AppException(ErrorCode.ACCESS_DENIED));
        boolean allowed = roadmap.getScope() == EAccessStatusRoadmap.PUBLIC
                || Objects.equals(roadmap.getOwnerId(), userId)
                || (roadmap.getPermissions() != null && roadmap.getPermissions().stream().anyMatch(p ->
                Objects.equals(p.getUserId(), userId) && p.getPermission() != null));
        if (!allowed) throw new AppException(ErrorCode.ACCESS_DENIED);
    }
}
