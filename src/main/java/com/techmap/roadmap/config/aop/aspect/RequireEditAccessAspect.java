package com.techmap.roadmap.config.aop.aspect;

import com.techmap.roadmap.config.aop.RoadmapAopUtils;
import com.techmap.roadmap.config.aop.annotation.RequireEditAccess;
import com.techmap.roadmap.config.aop.context.RoadmapContext;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import java.util.Collections;
import java.util.Objects;

@Aspect
@Component
@RequiredArgsConstructor
@Slf4j
public class RequireEditAccessAspect {

        private final RoadMapRepository roadMapRepository;

        @Around("@annotation(checkEdit)")
        public Object handleEditAccess(ProceedingJoinPoint joinPoint,
                        RequireEditAccess checkEdit) throws Throwable {

                String roadmapId = RoadmapAopUtils.resolveRoadmapId(joinPoint, checkEdit.roadmapIdParam());
                String userId = AuthenticationUtil.getUserIdFromToken();
                log.info("🔍 Checking edit access - roadmapId: {}, currentUserId: {}", roadmapId, userId);

                RoadMap roadMap = roadMapRepository.findById(roadmapId)
                                .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_EXISTED));

                log.info("📋 Roadmap info - id: {}, name: {}, ownerId: {}",
                                roadMap.getId(), roadMap.getName(), roadMap.getOwnerId());

                boolean isOwner = Objects.equals(roadMap.getOwnerId(), userId);
                log.info("🔐 Access check - isOwner: {} (ownerId={} vs userId={})",
                                isOwner, roadMap.getOwnerId(), userId);
                RoadMapAccessPermission p = (roadMap.getPermissions() == null
                                ? Collections.<RoadMapAccessPermission>emptyList()
                                : roadMap.getPermissions()).stream()
                                .filter(per -> per.getUserId().equals(userId))
                                .findFirst()
                                .orElse(null);

                boolean hasEditPermission = p != null && p.getPermission() == ERoadMapPermission.EDIT;

                if (!isOwner && !hasEditPermission) {
                        throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
                }

                RoadmapContext.setRoadmap(roadMap);
                return joinPoint.proceed();
        }

}
