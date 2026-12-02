package com.techmap.roadmap.grpc.client;

import com.memap.grpc.storage.FileInfoData;
import com.memap.grpc.storage.FileLookupServiceGrpc;
import com.memap.grpc.storage.GetFileInfosRequest;
import com.memap.grpc.storage.GetFileInfosResponse;
import com.memap.grpc.storage.GetFileInfoRequest;
import com.techmap.learning.dto.response.assignment.AssignmentSubmissionFileResponse;
import io.grpc.StatusRuntimeException;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
public class StorageGrpcClientImpl implements IStorageGrpcClient {

  private final long deadlineMs;

  private FileLookupServiceGrpc.FileLookupServiceBlockingStub storageStub;

  @Override
  public VideoMetadata getVideoMetadata(String fileId) {
    if (fileId == null || fileId.isBlank()) return null;
    if (storageStub == null) {
      throw new AppException(ErrorCode.STORAGE_SERVICE_UNAVAILABLE);
    }
    try {
      var response = storageStub.withWaitForReady().withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)
          .getFileInfo(GetFileInfoRequest.newBuilder().setFileId(fileId).build());
      if (!response.getFound() || !"video/mp4".equalsIgnoreCase(response.getContentType())
          || response.getVideoDurationMillis() <= 0) return null;
      return new VideoMetadata(fileId, response.getContentType(), response.getVideoDurationMillis());
    } catch (StatusRuntimeException unavailable) {
      log.warn("Storage gRPC getFileInfo failed for video metadata fileId={}: status={} description={} rootCause={}",
          fileId, unavailable.getStatus().getCode(), unavailable.getStatus().getDescription(), rootCause(unavailable));
      throw new AppException(ErrorCode.STORAGE_SERVICE_UNAVAILABLE);
    }
  }

  @Override
  public FileInfo getFileInfo(String fileId) {
    if (storageStub == null || fileId == null || fileId.isBlank()) return null;
    try {
      var response = storageStub.withWaitForReady().withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)
          .getFileInfo(GetFileInfoRequest.newBuilder().setFileId(fileId).build());
      return new FileInfo(response.getFound(), response.getOwnerId(), response.getContentType(), response.getSize(),
          response.getVideoDurationMillis());
    } catch (Exception failure) {
      log.warn("File info lookup failed for fileId {}: {}", fileId, failure.getMessage());
      return null;
    }
  }

  private String rootCause(Throwable failure) {
    Throwable root = failure;
    while (root.getCause() != null && root.getCause() != root) root = root.getCause();
    return root.getClass().getName() + ": " + root.getMessage();
  }

  public StorageGrpcClientImpl(@Value("${grpc.client.storage-service.deadline:5000}") long deadlineMs) {
    this.deadlineMs = deadlineMs;
  }

  @GrpcClient("storage-service")
  void setStorageStub(FileLookupServiceGrpc.FileLookupServiceBlockingStub storageStub) {
    this.storageStub = storageStub;
  }

  @Override
  public List<AssignmentSubmissionFileResponse> getFilesByIds(List<String> fileIds) {
    log.debug("gRPC getFilesByIds called for {} fileIds", fileIds != null ? fileIds.size() : 0);

    if (fileIds == null || fileIds.isEmpty() || storageStub == null) {
      return Collections.emptyList();
    }

    List<String> validIds = fileIds.stream()
        .filter(Objects::nonNull)
        .map(String::trim)
        .filter(id -> !id.isEmpty())
        .distinct()
        .toList();

    if (validIds.isEmpty()) {
      return Collections.emptyList();
    }

    try {
      GetFileInfosRequest request = GetFileInfosRequest.newBuilder()
          .addAllFileIds(validIds)
          .build();

      GetFileInfosResponse response = storageStub
          .withWaitForReady()
          .withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)
          .getFileInfos(request);

      Map<String, FileInfoData> filesMap = response.getFilesMap();
      return validIds.stream()
          .map(filesMap::get)
          .filter(Objects::nonNull)
          .map(this::toAssignmentSubmissionFileResponse)
          .toList();
    } catch (StatusRuntimeException exception) {
      log.warn("gRPC call failed for getFilesByIds: {} - {}",
          exception.getStatus().getCode(),
          exception.getStatus().getDescription());
      return Collections.emptyList();
    } catch (Exception exception) {
      log.error("Unexpected error in getFilesByIds: {}", exception.getMessage(), exception);
      return Collections.emptyList();
    }
  }

  private AssignmentSubmissionFileResponse toAssignmentSubmissionFileResponse(FileInfoData fileInfoData) {
    return AssignmentSubmissionFileResponse.builder()
        .fileId(fileInfoData.getFileId())
        .name(fileInfoData.getName())
        .originalName(fileInfoData.getOriginalName())
        .contentType(fileInfoData.getContentType())
        .size(fileInfoData.getSize())
        .ownerId(fileInfoData.getOwnerId())
        .downloadUrl(fileInfoData.getDownloadUrl())
        .createdAt(parseCreatedAt(fileInfoData.getCreatedAt()))
        .build();
  }

  private LocalDateTime parseCreatedAt(String createdAt) {
    if (createdAt == null || createdAt.isBlank()) {
      return null;
    }

    try {
      return LocalDateTime.parse(createdAt);
    } catch (DateTimeParseException exception) {
      log.debug("Unable to parse createdAt '{}' from storage-service", createdAt);
      return null;
    }
  }
}
