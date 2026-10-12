package com.techmap.roadmap.config.aop.aspect;

import com.techmap.roadmap.config.aop.RoadmapAopUtils;
import com.techmap.roadmap.config.aop.annotation.CheckRoadmapOwner;
import com.techmap.roadmap.config.aop.context.RoadmapContext;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.stereotype.Component;

@Aspect
@Component
@RequiredArgsConstructor
public class RoadmapOwnerAspect {
    private final RoadMapRepository roadMapRepository;

    @Before("@annotation(checkRoadmapOwner)")
    public void checkOwner(JoinPoint joinPoint, CheckRoadmapOwner checkRoadmapOwner) {

        String roadmapId = RoadmapAopUtils.resolveRoadmapId(joinPoint, checkRoadmapOwner.roadmapIdParam());

        // Lấy user từ token
        String currentUserId = AuthenticationUtil.getUserIdFromToken();

        // Check owner
        RoadMap roadMap = roadMapRepository.findByOwnerIdAndIdAndIsDeletedFalse(currentUserId, roadmapId)
                .orElseThrow(() -> new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE));
        RoadmapContext.setRoadmap(roadMap);
    }
}
