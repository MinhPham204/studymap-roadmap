package com.techmap.roadmap.service.impl;

import com.memap.grpc.profile.UserProfileData;
import com.memap.grpc.profile.UserProfileResponse;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.shared.enums.ERole;
import com.techmap.roadmap.grpc.client.IProfileGrpcClient;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Service for syncing user roles from Profile Service via gRPC
 * into RoadMapAccessPermission documents.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE, makeFinal = true)
public class ProfileSyncService {

  IProfileGrpcClient profileGrpcClient;
  RoadMapRepository roadMapRepository;

  /**
   * Sync roles for all RoadMapAccessPermission entries that have null role.
   * This updates the role field directly in the RoadMap documents.
   *
   * @return number of permissions updated
   */
  public int syncRolesForAllRoadmaps() {
    log.info("Starting role sync for all roadmaps...");

    List<RoadMap> allRoadmaps = roadMapRepository.findAll();
    if (allRoadmaps.isEmpty()) {
      log.info("No roadmaps found");
      return 0;
    }

    // Collect all userIds from permissions that have null role
    Set<String> userIdsNeedingSync = new HashSet<>();
    List<RoadMap> roadmapsNeedingUpdate = new ArrayList<>();

    for (RoadMap roadmap : allRoadmaps) {
      if (roadmap.getPermissions() == null || roadmap.getPermissions().isEmpty()) {
        continue;
      }

      boolean needsUpdate = false;
      for (RoadMapAccessPermission permission : roadmap.getPermissions()) {
        if (permission.getUserId() != null && permission.getRole() == null) {
          userIdsNeedingSync.add(permission.getUserId());
          needsUpdate = true;
        }
      }

      if (needsUpdate) {
        roadmapsNeedingUpdate.add(roadmap);
      }
    }

    if (userIdsNeedingSync.isEmpty()) {
      log.info("No permissions with null role found - nothing to sync");
      return 0;
    }

    log.info("Found {} userIds needing role sync across {} roadmaps",
        userIdsNeedingSync.size(), roadmapsNeedingUpdate.size());

    // Fetch roles from Profile Service
    Map<String, ERole> userRoles = fetchUserRoles(new ArrayList<>(userIdsNeedingSync));

    if (userRoles.isEmpty()) {
      log.warn("Could not fetch any roles from Profile Service");
      return 0;
    }

    log.info("Fetched roles for {} users from Profile Service", userRoles.size());

    // Update permissions in roadmaps
    int totalUpdated = 0;
    for (RoadMap roadmap : roadmapsNeedingUpdate) {
      int updated = updateRoadmapPermissionRoles(roadmap, userRoles);
      if (updated > 0) {
        roadMapRepository.save(roadmap);
        totalUpdated += updated;
      }
    }

    log.info("Role sync completed: {} permissions updated", totalUpdated);
    return totalUpdated;
  }

  /**
   * Sync role for a specific user across all roadmaps they have access to.
   *
   * @param userId the user ID to sync
   * @return number of permissions updated
   */
  public int syncRoleForUser(String userId) {
    if (userId == null || userId.isBlank()) {
      return 0;
    }

    ERole role = fetchUserRole(userId);
    if (role == null) {
      log.warn("Could not fetch role for userId: {}", userId);
      return 0;
    }

    // Find all roadmaps where this user has permissions
    List<RoadMap> allRoadmaps = roadMapRepository.findAll();
    int totalUpdated = 0;

    for (RoadMap roadmap : allRoadmaps) {
      if (roadmap.getPermissions() == null) {
        continue;
      }

      boolean updated = false;
      for (RoadMapAccessPermission permission : roadmap.getPermissions()) {
        if (userId.equals(permission.getUserId()) && permission.getRole() == null) {
          permission.setRole(role);
          updated = true;
          totalUpdated++;
        }
      }

      if (updated) {
        roadMapRepository.save(roadmap);
      }
    }

    return totalUpdated;
  }

  /**
   * Fetch role for a single user from Profile Service.
   *
   * @param userId the user ID
   * @return the user's role, or null if not found
   */
  public ERole fetchUserRole(String userId) {
    try {
      UserProfileResponse response = profileGrpcClient.getUserProfile(userId);
      if (response.getFound()) {
        return parseRole(response.getRole());
      }
    } catch (Exception e) {
      log.error("Failed to fetch role for userId {}: {}", userId, e.getMessage());
    }
    return null;
  }

  /**
   * Fetch roles for multiple users from Profile Service (batch).
   *
   * @param userIds list of user IDs
   * @return map of userId to ERole
   */
  public Map<String, ERole> fetchUserRoles(List<String> userIds) {
    if (userIds == null || userIds.isEmpty()) {
      return Collections.emptyMap();
    }

    Map<String, ERole> result = new HashMap<>();

    try {
      Map<String, UserProfileData> profiles = profileGrpcClient.getUserProfiles(userIds);

      for (Map.Entry<String, UserProfileData> entry : profiles.entrySet()) {
        ERole role = parseRole(entry.getValue().getRole());
        if (role != null) {
          result.put(entry.getKey(), role);
        }
      }
    } catch (Exception e) {
      log.error("Failed to fetch roles for {} userIds: {}", userIds.size(), e.getMessage());
    }

    return result;
  }

  /**
   * Update permission roles in a roadmap using the provided role map.
   *
   * @param roadmap   the roadmap to update
   * @param userRoles map of userId to ERole
   * @return number of permissions updated
   */
  private int updateRoadmapPermissionRoles(RoadMap roadmap, Map<String, ERole> userRoles) {
    if (roadmap.getPermissions() == null) {
      return 0;
    }

    int updated = 0;
    for (RoadMapAccessPermission permission : roadmap.getPermissions()) {
      if (permission.getUserId() != null && permission.getRole() == null) {
        ERole role = userRoles.get(permission.getUserId());
        if (role != null) {
          permission.setRole(role);
          updated++;
          log.debug("Updated role for userId {} in roadmap {}: {}",
              permission.getUserId(), roadmap.getId(), role);
        }
      }
    }

    return updated;
  }

  /**
   * Parse role string to ERole enum.
   *
   * @param roleStr the role string from gRPC response
   * @return the ERole enum value, or null if invalid
   */
  private ERole parseRole(String roleStr) {
    if (roleStr == null || roleStr.isBlank()) {
      return null;
    }
    try {
      return ERole.valueOf(roleStr.toUpperCase());
    } catch (IllegalArgumentException e) {
      log.warn("Unknown role: {}", roleStr);
      return null;
    }
  }
}
