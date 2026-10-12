package com.techmap.roadmap.controller;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.roadmap.dto.request.roadmappermission.*;
import com.techmap.roadmap.dto.response.excelimport.ExcelImportJobResponse;
import com.techmap.roadmap.dto.response.roadmappermission.RemoveRoadmapPermissionResponse;
import com.techmap.roadmap.dto.response.roadmappermission.RolePermissionResponse;
import com.techmap.roadmap.dto.response.roadmappermission.UpdateRoadmapPermisisonResponse;
import com.techmap.roadmap.service.IExcelImportService;
import com.techmap.shared.enums.ERole;
import com.techmap.roadmap.service.IRoadMapAccessPermissionService;
import com.techmap.shared.utils.AuthenticationUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@Slf4j
@RestController
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequestMapping("api/roadmap")
@Tag(name = "RoadMap Access Permission controller")
@PreAuthorize("hasRole('TEACHER')")
public class RoadMapAccessPermissionController {
        IRoadMapAccessPermissionService roadMapAccessPermissionService;
        IExcelImportService excelImportService;

        /*
         * This controller is used for add user with permission for access roadmap
         */
        @Operation(summary = "Update user permission of roadmap")
        @PostMapping("/scope/user/{roadmapId}")
        public ApiResponse<UpdateRoadmapPermisisonResponse> addRoadMapPermission(@PathVariable("roadmapId") String id,
                        @RequestBody @Valid UpdateRoadmapPermissionRequest roadmapPermisisonRequest) {
                return ApiResponse.<UpdateRoadmapPermisisonResponse>builder()
                                .result(roadMapAccessPermissionService.updateRoadMapPermission(id,
                                                roadmapPermisisonRequest))
                                .message("Add user permission success")
                                .build();
        }

        /*
         * This controller is used for update user with permission for access roadmap
         */
        @Operation(summary = "Remove user permission")
        @DeleteMapping("/scope/user/{roadmapId}")
        public ApiResponse<RemoveRoadmapPermissionResponse> removeRoadMapPermission(
                        @PathVariable("roadmapId") String id,
                        @RequestBody @Valid RemoveRoadmapPermissionRequest roadmapPermisisonRequest) {
                return ApiResponse.<RemoveRoadmapPermissionResponse>builder()
                                .result(roadMapAccessPermissionService.removeRoadMapPermission(id,
                                                roadmapPermisisonRequest))
                                .message("Remove user permission success")
                                .build();
        }

        // ==================== Role-based CRUD APIs ====================

        @Operation(summary = "Add teacher to roadmap", description = "Add a user as teacher to this roadmap. Only owner can perform this action.")
        @PostMapping("/{roadmapId}/teachers")
        public ApiResponse<RolePermissionResponse> addTeacher(
                        @PathVariable("roadmapId") String roadmapId,
                        @RequestBody @Valid AddTeacherRequest request) {
                return ApiResponse.<RolePermissionResponse>builder()
                                .result(roadMapAccessPermissionService.addTeacher(roadmapId, request))
                                .message("Teacher added successfully")
                                .build();
        }

        @Operation(summary = "Add student to roadmap", description = "Add a user as student to this roadmap. Only owner can perform this action.")
        @PostMapping("/{roadmapId}/students")
        public ApiResponse<RolePermissionResponse> addStudent(
                        @PathVariable("roadmapId") String roadmapId,
                        @RequestBody @Valid AddStudentRequest request) {
                return ApiResponse.<RolePermissionResponse>builder()
                                .result(roadMapAccessPermissionService.addStudent(roadmapId, request))
                                .message("Student added successfully")
                                .build();
        }

        @Operation(summary = "Get permissions by role", description = "Get all users with permissions for this roadmap, optionally filtered by role (TEACHER/STUDENT).")
        @GetMapping("/{roadmapId}/permissions")
        public ApiResponse<List<RolePermissionResponse>> getUsersByRole(
                        @PathVariable("roadmapId") String roadmapId,
                        @RequestParam(value = "role", required = false) ERole role) {
                return ApiResponse.<List<RolePermissionResponse>>builder()
                                .result(roadMapAccessPermissionService.getUsersByRole(roadmapId, role))
                                .build();
        }

        @Operation(summary = "Update user role", description = "Change a user's role (e.g., promote STUDENT to TEACHER). Only owner can perform this action.")
        @PatchMapping("/{roadmapId}/permissions/{userId}/role")
        public ApiResponse<RolePermissionResponse> updateUserRole(
                        @PathVariable("roadmapId") String roadmapId,
                        @PathVariable("userId") String userId,
                        @RequestBody @Valid UpdateUserRoleRequest request) {
                return ApiResponse.<RolePermissionResponse>builder()
                                .result(roadMapAccessPermissionService.updateUserRole(roadmapId, userId, request))
                                .message("User role updated successfully")
                                .build();
        }

        @Operation(summary = "Remove teacher from roadmap", description = "Remove a teacher from this roadmap. Only owner can perform this action.")
        @DeleteMapping("/{roadmapId}/teachers/{userId}")
        public ApiResponse<RemoveRoadmapPermissionResponse> removeTeacher(
                        @PathVariable("roadmapId") String roadmapId,
                        @PathVariable("userId") String userId) {
                return ApiResponse.<RemoveRoadmapPermissionResponse>builder()
                                .result(roadMapAccessPermissionService.removeTeacher(roadmapId, userId))
                                .message("Teacher removed successfully")
                                .build();
        }

        @Operation(summary = "Remove student from roadmap", description = "Remove a student from this roadmap. Only owner can perform this action.")
        @DeleteMapping("/{roadmapId}/students/{userId}")
        public ApiResponse<RemoveRoadmapPermissionResponse> removeStudent(
                        @PathVariable("roadmapId") String roadmapId,
                        @PathVariable("userId") String userId) {
                return ApiResponse.<RemoveRoadmapPermissionResponse>builder()
                                .result(roadMapAccessPermissionService.removeStudent(roadmapId, userId))
                                .message("Student removed successfully")
                                .build();
        }

        // ==================== Excel Import APIs ====================

        @Operation(summary = "Import permissions from Excel file",
                description = "Upload an Excel file to bulk import user permissions. Only roadmap owner can perform this action. File must be .xlsx or .xls with columns: Email, Permission (VIEW/EDIT), Role (TEACHER/STUDENT).")
        @PostMapping(value = "/{roadmapId}/permissions/import", consumes = "multipart/form-data")
        public ApiResponse<ExcelImportJobResponse> importPermissions(
                        @PathVariable("roadmapId") String roadmapId,
                        @RequestParam("file") MultipartFile file) {
                String requestedBy = AuthenticationUtil.getUserIdFromToken();
                return ApiResponse.<ExcelImportJobResponse>builder()
                                .result(excelImportService.createImportJob(roadmapId, requestedBy, file))
                                .message("Import job created successfully")
                                .build();
        }

        @Operation(summary = "Get import job status",
                description = "Poll for the status of an Excel import job. Only the job creator can access this endpoint.")
        @GetMapping("/import-jobs/{jobId}")
        public ApiResponse<ExcelImportJobResponse> getImportJobStatus(@PathVariable("jobId") String jobId) {
                String requestedBy = AuthenticationUtil.getUserIdFromToken();
                return ApiResponse.<ExcelImportJobResponse>builder()
                                .result(excelImportService.getJobStatus(jobId, requestedBy))
                                .build();
        }

        @Operation(summary = "Get import jobs for roadmap",
                description = "Get all import jobs for a specific roadmap.")
        @GetMapping("/{roadmapId}/import-jobs")
        public ApiResponse<List<ExcelImportJobResponse>> getImportJobs(@PathVariable("roadmapId") String roadmapId) {
                return ApiResponse.<List<ExcelImportJobResponse>>builder()
                                .result(excelImportService.getJobsByRoadmap(roadmapId))
                                .build();
        }
}
