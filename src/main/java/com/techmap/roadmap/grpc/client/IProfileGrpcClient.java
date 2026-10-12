package com.techmap.roadmap.grpc.client;

import com.memap.grpc.profile.UserProfileData;
import com.memap.grpc.profile.UserProfileResponse;

import java.util.List;
import java.util.Map;

/**
 * gRPC client interface for Profile Service lookups.
 * Provides methods for fetching user profiles from Profile Service.
 */
public interface IProfileGrpcClient {

  /**
   * Get single user profile by userId.
   *
   * @param userId the user ID to lookup
   * @return UserProfileResponse containing profile data or found=false if not
   *         found
   */
  UserProfileResponse getUserProfile(String userId);

  /**
   * Get single user profile by email.
   *
   * @param email the email to lookup
   * @return UserProfileResponse containing profile data or found=false if not
   *         found
   */
  UserProfileResponse getUserByEmail(String email);

  /**
   * Get multiple user profiles by userIds (batch lookup).
   *
   * @param userIds list of user IDs to lookup
   * @return Map of userId to UserProfileData for found users
   */
  Map<String, UserProfileData> getUserProfiles(List<String> userIds);
}
