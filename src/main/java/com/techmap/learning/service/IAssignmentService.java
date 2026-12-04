package com.techmap.learning.service;

import com.techmap.learning.dto.request.assignment.CreateAssignmentRequest;
import com.techmap.learning.dto.request.DuplicateContentRequest;
import com.techmap.learning.dto.request.assignment.UpdateAssignmentFileUrlRequest;
import com.techmap.learning.dto.request.assignment.UpdateAssignmentRequest;
import com.techmap.learning.dto.response.assignment.AssignmentResponse;
import com.techmap.roadmap.dto.response.PageResponse;

public interface IAssignmentService {
  com.techmap.learning.dto.response.assignment.AssignmentResponse duplicateAssignment(String id, DuplicateContentRequest request);

    AssignmentResponse createAssignment(String roadmapId, CreateAssignmentRequest request);

    AssignmentResponse createLibraryAssignment(CreateAssignmentRequest request);

    AssignmentResponse createClassAssignment(CreateAssignmentRequest request);

    AssignmentResponse updateAssignment(String id, UpdateAssignmentRequest request);

    AssignmentResponse updateFileUrl(String id, UpdateAssignmentFileUrlRequest request);

    void deleteAssignment(String id);

    AssignmentResponse getAssignment(String id);

    PageResponse<AssignmentResponse> getAssignmentsByRoadmap(String roadmapId, int page, int size, boolean visibleOnly);

    PageResponse<AssignmentResponse> getMyAssignments(String roadmapId, int page, int size);
    PageResponse<AssignmentResponse> getMyAssignments(String roadmapId, int page, int size, String allocationId);

    PageResponse<AssignmentResponse> getStudentWorkspace(String roadmapId, int page, int size);
    PageResponse<AssignmentResponse> getStudentWorkspace(String roadmapId, int page, int size, String allocationId);
  PageResponse<AssignmentResponse> getStudentWorkspace(String roadmapId, int page, int size, String allocationId, String roadmapVersionId);
}
