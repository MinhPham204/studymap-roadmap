package com.techmap.roadmap.config.aop.aspect;

import com.techmap.roadmap.config.aop.annotation.CheckRoadmapAccess;
import com.techmap.roadmap.config.aop.RoadmapAopUtils;
import com.techmap.roadmap.config.aop.context.RoadmapContext;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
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

@Aspect
@Component
@RequiredArgsConstructor
@Slf4j
public class CheckRoadmapAccessAspect {

    private final RoadMapRepository roadMapRepository;

    @Around("@annotation(checkAccess)")
    public Object handleRoadmapAccess(ProceedingJoinPoint joinPoint,
            CheckRoadmapAccess checkAccess) throws Throwable {

        String roadmapId = RoadmapAopUtils.resolveRoadmapId(joinPoint, checkAccess.roadmapIdParam());
        RoadMap roadMap = roadMapRepository.findById(roadmapId)
                .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_EXISTED));

        String userId = AuthenticationUtil.getUserIdFromToken();
        boolean isOwner = roadMap.getOwnerId().equals(userId);

        // Resolve permission
        RoadMapAccessPermission p = roadMap.getPermissions().stream()
                .filter(x -> x.getUserId().equals(userId))
                .findFirst()
                .orElse(null);

        boolean hasEdit = (p != null && p.getPermission() == ERoadMapPermission.EDIT) || isOwner;
        boolean isPublic = roadMap.getScope() == EAccessStatusRoadmap.PUBLIC;
        boolean hasView = isPublic || hasEdit || (p != null && p.getPermission() == ERoadMapPermission.VIEW);

        // Public roadmaps can be viewed by any authenticated user. Group roadmaps
        // still require ownership or an explicit permission entry.
        if (!isOwner && !hasView)
            throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);

        RoadmapContext.setRoadmap(roadMap);
        if (isOwner)
            RoadmapContext.setPermissionContext(ERoadMapPermission.OWNER);
        else if (isPublic && !hasEdit)
            RoadmapContext.setPermissionContext(ERoadMapPermission.VIEW);
        else if (hasView && !hasEdit)
            RoadmapContext.setPermissionContext(ERoadMapPermission.VIEW);
        else if (hasEdit)
            RoadmapContext.setPermissionContext(ERoadMapPermission.EDIT);
        return joinPoint.proceed();
    }

}
