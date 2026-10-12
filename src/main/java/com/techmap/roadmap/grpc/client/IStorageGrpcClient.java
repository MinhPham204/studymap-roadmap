package com.techmap.roadmap.grpc.client;

import com.techmap.learning.dto.response.assignment.AssignmentSubmissionFileResponse;

import java.util.List;

public interface IStorageGrpcClient {

  List<AssignmentSubmissionFileResponse> getFilesByIds(List<String> fileIds);
}
