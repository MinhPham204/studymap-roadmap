package com.techmap.roadmap.config.aop.context;

import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.enums.ERoadMapPermission;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class RoadmapContext {
    private static final ThreadLocal<RoadMap> context = new ThreadLocal<>();
    private static final ThreadLocal<ERoadMapPermission> permissionContext = new ThreadLocal<>();
    public static void setRoadmap(RoadMap roadMap) {
        context.set(roadMap);
    }

    public static RoadMap getRoadmap() {
        return context.get();
    }
    public static void setPermissionContext(ERoadMapPermission permission) {
        permissionContext.set(permission);
    }
    public static ERoadMapPermission getPermissionContext() {
        return permissionContext.get();
    }
    public static void clear() {
        context.remove();
    }
}

