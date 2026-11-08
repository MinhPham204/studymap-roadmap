package com.techmap.roadmap.grpc.client;

import com.techmap.learning.dto.response.assignment.AssignmentSubmissionFileResponse;

import java.util.List;

public interface IStorageGrpcClient {

  record VideoMetadata(String fileId, String contentType, long durationMillis) { }

  default VideoMetadata getVideoMetadata(String fileId) { return null; }

  List<AssignmentSubmissionFileResponse> getFilesByIds(List<String> fileIds);
}
