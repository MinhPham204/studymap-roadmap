package com.techmap.roadmap.grpc.client;

import com.techmap.learning.dto.response.assignment.AssignmentSubmissionFileResponse;

import java.util.List;

public interface IStorageGrpcClient {

  record VideoMetadata(String fileId, String contentType, long durationMillis) { }

  default VideoMetadata getVideoMetadata(String fileId) { return null; }

  /** What storage knows about a file; {@code found=false} when it does not exist. */
  record FileInfo(boolean found, String ownerId, String contentType, long size, long videoDurationMillis) { }

  /** Returns null when storage could not be asked (callers must treat that as unreadable). */
  default FileInfo getFileInfo(String fileId) { return null; }

  List<AssignmentSubmissionFileResponse> getFilesByIds(List<String> fileIds);
}
