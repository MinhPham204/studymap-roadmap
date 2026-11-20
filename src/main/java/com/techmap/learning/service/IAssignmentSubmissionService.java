package com.techmap.learning.service;

import com.techmap.learning.dto.request.assignment.GradeSubmissionRequest;
import com.techmap.learning.dto.request.assignment.SubmitAssignmentRequest;
import com.techmap.learning.dto.response.assignment.AssignmentSubmissionResponse;
import com.techmap.roadmap.dto.response.PageResponse;

public interface IAssignmentSubmissionService {

    AssignmentSubmissionResponse submit(String assignmentId, SubmitAssignmentRequest request);

    PageResponse<AssignmentSubmissionResponse> getSubmissions(String assignmentId, int page, int size);
    PageResponse<AssignmentSubmissionResponse> getSubmissions(String assignmentId, int page, int size, String allocationId, String logicalActivityId);

    AssignmentSubmissionResponse gradeSubmission(String assignmentId, String subId, GradeSubmissionRequest request);

    AssignmentSubmissionResponse getMySubmission(String assignmentId);
    AssignmentSubmissionResponse getMySubmission(String assignmentId, String allocationId);
    AssignmentSubmissionResponse getMySubmission(String assignmentId, String allocationId, String logicalActivityId);
}

