package com.techmap.roadmap.service;

import com.techmap.roadmap.dto.request.roadmappermission.*;
import com.techmap.roadmap.dto.response.roadmappermission.RemoveRoadmapPermissionResponse;
import com.techmap.roadmap.dto.response.roadmappermission.RolePermissionResponse;
import com.techmap.roadmap.dto.response.roadmappermission.UpdateRoadmapPermisisonResponse;
import com.techmap.shared.enums.ERole;

import java.util.List;

public interface IRoadMapAccessPermissionService {
        UpdateRoadmapPermisisonResponse updateRoadMapPermission(String roadmapId,
                        UpdateRoadmapPermissionRequest updateRoadmapPermisisonRequest);

        RemoveRoadmapPermissionResponse removeRoadMapPermission(String roadmapId,
                        RemoveRoadmapPermissionRequest removeRoadmapPermisisonRequest);

        // Role-based CRUD methods
        RolePermissionResponse addTeacher(String roadmapId, AddTeacherRequest request);

        RolePermissionResponse addStudent(String roadmapId, AddStudentRequest request);

        List<RolePermissionResponse> getUsersByRole(String roadmapId, ERole role);

        RolePermissionResponse updateUserRole(String roadmapId, String userId, UpdateUserRoleRequest request);

        RemoveRoadmapPermissionResponse removeTeacher(String roadmapId, String userId);

        RemoveRoadmapPermissionResponse removeStudent(String roadmapId, String userId);
}
