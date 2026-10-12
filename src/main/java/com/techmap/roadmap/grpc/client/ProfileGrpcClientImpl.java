package com.techmap.roadmap.grpc.client;

import com.memap.grpc.profile.*;
import io.grpc.StatusRuntimeException;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * gRPC client implementation for Profile Service lookups.
 * Provides graceful error handling and fallback for service unavailability.
 */
@Slf4j
@Component
public class ProfileGrpcClientImpl implements IProfileGrpcClient {

  @GrpcClient("profile-service")
  private ProfileLookupServiceGrpc.ProfileLookupServiceBlockingStub profileStub;

  /**
   * Get single user profile by userId.
   * Returns a response with found=false if the user doesn't exist or service is
   * unavailable.
   *
   * @param userId the user ID to lookup
   * @return UserProfileResponse containing profile data or found=false
   */
  @Override
  public UserProfileResponse getUserProfile(String userId) {
    log.debug("gRPC getUserProfile called for userId: {}", userId);

    if (userId == null || userId.isBlank()) {
      return buildEmptyResponse(userId);
    }

    try {
      GetUserProfileRequest request = GetUserProfileRequest.newBuilder()
          .setUserId(userId)
          .build();

      UserProfileResponse response = profileStub.getUserProfile(request);
      log.debug("gRPC getUserProfile response for userId {}: found={}", userId, response.getFound());
      return response;

    } catch (StatusRuntimeException e) {
      log.warn("gRPC call failed for getUserProfile userId={}: {} - {}",
          userId, e.getStatus().getCode(), e.getStatus().getDescription());
      return buildEmptyResponse(userId);

    } catch (Exception e) {
      log.error("Unexpected error in getUserProfile for userId {}: {}", userId, e.getMessage(), e);
      return buildEmptyResponse(userId);
    }
  }

  /**
   * Get single user profile by email.
   * Returns a response with found=false if the user doesn't exist or service is
   * unavailable.
   *
   * @param email the email to lookup
   * @return UserProfileResponse containing profile data or found=false
   */
  @Override
  public UserProfileResponse getUserByEmail(String email) {
    log.debug("gRPC getUserByEmail called for email: {}", email);

    if (email == null || email.isBlank()) {
      return buildEmptyResponse("");
    }

    try {
      GetUserByEmailRequest request = GetUserByEmailRequest.newBuilder()
          .setEmail(email)
          .build();

      UserProfileResponse response = profileStub.getUserByEmail(request);
      log.debug("gRPC getUserByEmail response for email {}: found={}", email, response.getFound());
      return response;

    } catch (StatusRuntimeException e) {
      log.warn("gRPC call failed for getUserByEmail email={}: {} - {}",
          email, e.getStatus().getCode(), e.getStatus().getDescription());
      return buildEmptyResponse("");

    } catch (Exception e) {
      log.error("Unexpected error in getUserByEmail for email {}: {}", email, e.getMessage(), e);
      return buildEmptyResponse("");
    }
  }

  /**
   * Get multiple user profiles by userIds (batch lookup).
   * Returns empty map if service is unavailable.
   *
   * @param userIds list of user IDs to lookup
   * @return Map of userId to UserProfileData for found users
   */
  @Override
  public Map<String, UserProfileData> getUserProfiles(List<String> userIds) {
    log.debug("gRPC getUserProfiles called for {} userIds", userIds != null ? userIds.size() : 0);

    if (userIds == null || userIds.isEmpty()) {
      return Collections.emptyMap();
    }

    try {
      GetUserProfilesRequest request = GetUserProfilesRequest.newBuilder()
          .addAllUserIds(userIds)
          .build();

      UserProfilesResponse response = profileStub.getUserProfiles(request);
      Map<String, UserProfileData> profiles = response.getProfilesMap();
      log.debug("gRPC getUserProfiles response: {} profiles found for {} requested",
          profiles.size(), userIds.size());
      return profiles;

    } catch (StatusRuntimeException e) {
      log.warn("gRPC call failed for getUserProfiles: {} - {}",
          e.getStatus().getCode(), e.getStatus().getDescription());
      return Collections.emptyMap();

    } catch (Exception e) {
      log.error("Unexpected error in getUserProfiles: {}", e.getMessage(), e);
      return Collections.emptyMap();
    }
  }

  /**
   * Build an empty response for fallback scenarios.
   *
   * @param userId the user ID
   * @return UserProfileResponse with found=false
   */
  private UserProfileResponse buildEmptyResponse(String userId) {
    return UserProfileResponse.newBuilder()
        .setUserId(userId != null ? userId : "")
        .setFound(false)
        .setDisplayName("")
        .setEmail("")
        .setAvatarUrl("")
        .build();
  }
}
