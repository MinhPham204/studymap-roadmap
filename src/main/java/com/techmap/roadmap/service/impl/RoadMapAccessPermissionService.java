package com.techmap.roadmap.service.impl;

import com.memap.grpc.profile.UserProfileResponse;
import com.techmap.roadmap.config.aop.annotation.CheckRoadmapOwner;
import com.techmap.roadmap.config.aop.context.RoadmapContext;
import com.techmap.roadmap.dto.request.roadmappermission.*;
import com.techmap.roadmap.dto.response.roadmappermission.UpdateRoadmapPermisisonResponse;
import com.techmap.roadmap.dto.response.roadmappermission.RemoveRoadmapPermissionResponse;
import com.techmap.roadmap.dto.response.roadmappermission.RolePermissionResponse;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.shared.enums.ERole;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.roadmap.grpc.client.IProfileGrpcClient;
import com.techmap.roadmap.messaging.NotificationEventMessage;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.IRoadMapAccessPermissionService;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Transactional
public class RoadMapAccessPermissionService implements IRoadMapAccessPermissionService {
        RoadMapRepository roadMapRepository;
        NotificationStreamPublisher notificationStreamPublisher;
        IProfileGrpcClient profileGrpcClient;

        @Override
        @CheckRoadmapOwner(roadmapIdParam = "roadmapId")
        public UpdateRoadmapPermisisonResponse updateRoadMapPermission(
                        String roadmapId,
                        UpdateRoadmapPermissionRequest updateRoadmapPermisisonRequest) {
                RoadMap roadMap = RoadmapContext.getRoadmap();
                String userIdUpdate = updateRoadmapPermisisonRequest.getUserId();
                ERoadMapPermission newPermission = updateRoadmapPermisisonRequest.getPermission();
                List<RoadMapAccessPermission> permissions = roadMap.getPermissions();
                Optional<RoadMapAccessPermission> existingPermissionOpt = permissions.stream()
                                .filter(p -> p.getUserId().equals(userIdUpdate))
                                .findFirst();

                boolean isNewMember = existingPermissionOpt.isEmpty();
                if (existingPermissionOpt.isPresent()) {
                        RoadMapAccessPermission permission = existingPermissionOpt.get();
                        permission.setPermission(newPermission);
                } else {
                        RoadMapAccessPermission permission = RoadMapAccessPermission
                                        .builder()
                                        .userId(userIdUpdate)
                                        .permission(newPermission)
                                        .build();
                        permissions.add(permission);
                }
                roadMapRepository.save(roadMap);

                if (isNewMember) {
                        notifyMemberAdded(userIdUpdate, roadMap.getId(), roadMap.getName(), null);
                }

                return UpdateRoadmapPermisisonResponse.builder()
                                .userId(userIdUpdate)
                                .permission(updateRoadmapPermisisonRequest.getPermission())
                                .build();
        }

        @Override
        @CheckRoadmapOwner(roadmapIdParam = "roadmapId")
        public RemoveRoadmapPermissionResponse removeRoadMapPermission(
                        String roadmapId,
                        RemoveRoadmapPermissionRequest request) {
                RoadMap roadMap = RoadmapContext.getRoadmap();
                String userIdToRemove = request.getUserId();

                List<RoadMapAccessPermission> permissions = roadMap.getPermissions();

                Optional<RoadMapAccessPermission> permissionOpt = permissions.stream()
                                .filter(p -> p.getUserId().equals(userIdToRemove))
                                .findFirst();

                if (roadMap.getOwnerId().equals(userIdToRemove)) {
                        throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
                }

                permissions.remove(permissionOpt.get());

                roadMapRepository.save(roadMap);

                try {
                        String ownerId = AuthenticationUtil.getUserIdFromToken();
                        if (Objects.equals(ownerId, userIdToRemove)) {
                                return RemoveRoadmapPermissionResponse.builder()
                                                .removed(true)
                                                .build();
                        }
                        String ownerName = resolveSenderName(ownerId);
                        notificationStreamPublisher.publish(
                                        NotificationEventMessage.builder()
                                                        .templateKey("ROADMAP_ACCESS_REMOVED")
                                                        .originService("roadmap-service")
                                                        .receiverUserId(userIdToRemove)
                                                        .referenceType("ROADMAP")
                                                        .referenceId(roadMap.getId())
                                                        .metadata(Map.of(
                                                                        "roadmapName", roadMap.getName(),
                                                                        "senderName", ownerName))
                                                        .build());
                } catch (Exception e) {
                        log.warn("Failed to send access removal notification to user {}: {}", userIdToRemove,
                                        e.getMessage());
                }

                return RemoveRoadmapPermissionResponse.builder()
                                .removed(true)
                                .build();
        }

        @Override
        @CheckRoadmapOwner(roadmapIdParam = "roadmapId")
        public RolePermissionResponse addTeacher(String roadmapId, AddTeacherRequest request) {
                RoadMap roadMap = RoadmapContext.getRoadmap();
                String userId = request.getUserId();
                ERoadMapPermission permission = request.getPermission();

                List<RoadMapAccessPermission> permissions = roadMap.getPermissions();
                Optional<RoadMapAccessPermission> existingOpt = permissions.stream()
                                .filter(p -> p.getUserId().equals(userId))
                                .findFirst();

                RoadMapAccessPermission accessPermission;
                if (existingOpt.isPresent()) {
                        accessPermission = existingOpt.get();
                        accessPermission.setRole(ERole.TEACHER);
                        accessPermission.setPermission(permission);
                } else {
                        accessPermission = RoadMapAccessPermission.builder()
                                        .userId(userId)
                                        .permission(permission)
                                        .role(ERole.TEACHER)
                                        .build();
                        permissions.add(accessPermission);
                }
                roadMapRepository.save(roadMap);
                notifyMemberAdded(userId, roadMap.getId(), roadMap.getName(), ERole.TEACHER);

                return RolePermissionResponse.builder()
                                .userId(userId)
                                .permission(accessPermission.getPermission())
                                .role(ERole.TEACHER)
                                .build();
        }

        @Override
        @CheckRoadmapOwner(roadmapIdParam = "roadmapId")
        public RolePermissionResponse addStudent(String roadmapId, AddStudentRequest request) {
                RoadMap roadMap = RoadmapContext.getRoadmap();
                String userId = request.getUserId();
                ERoadMapPermission permission = request.getPermission();

                List<RoadMapAccessPermission> permissions = roadMap.getPermissions();

                Optional<RoadMapAccessPermission> existingOpt = permissions.stream()
                                .filter(p -> p.getUserId().equals(userId))
                                .findFirst();

                RoadMapAccessPermission accessPermission;
                if (existingOpt.isPresent()) {
                        accessPermission = existingOpt.get();
                        accessPermission.setRole(ERole.STUDENT);
                        accessPermission.setPermission(permission);
                } else {
                        accessPermission = RoadMapAccessPermission.builder()
                                        .userId(userId)
                                        .permission(permission)
                                        .role(ERole.STUDENT)
                                        .build();
                        permissions.add(accessPermission);
                }
                roadMapRepository.save(roadMap);
                notifyMemberAdded(userId, roadMap.getId(), roadMap.getName(), ERole.STUDENT);

                return RolePermissionResponse.builder()
                                .userId(userId)
                                .permission(accessPermission.getPermission())
                                .role(ERole.STUDENT)
                                .build();
        }

        @Override
        @CheckRoadmapOwner(roadmapIdParam = "roadmapId")
        public List<RolePermissionResponse> getUsersByRole(String roadmapId, ERole role) {
                RoadMap roadMap = RoadmapContext.getRoadmap();
                List<RoadMapAccessPermission> permissions = roadMap.getPermissions();

                return permissions.stream()
                                .filter(p -> role == null || role.equals(p.getRole()))
                                .map(p -> RolePermissionResponse.builder()
                                                .userId(p.getUserId())
                                                .permission(p.getPermission())
                                                .role(p.getRole())
                                                .build())
                                .toList();
        }

        @Override
        @CheckRoadmapOwner(roadmapIdParam = "roadmapId")
        public RolePermissionResponse updateUserRole(String roadmapId, String userId, UpdateUserRoleRequest request) {
                RoadMap roadMap = RoadmapContext.getRoadmap();
                List<RoadMapAccessPermission> permissions = roadMap.getPermissions();

                RoadMapAccessPermission accessPermission = permissions.stream()
                                .filter(p -> p.getUserId().equals(userId))
                                .findFirst()
                                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));

                accessPermission.setRole(request.getRole());
                roadMapRepository.save(roadMap);

                return RolePermissionResponse.builder()
                                .userId(userId)
                                .permission(accessPermission.getPermission())
                                .role(accessPermission.getRole())
                                .build();
        }

        @Override
        @CheckRoadmapOwner(roadmapIdParam = "roadmapId")
        public RemoveRoadmapPermissionResponse removeTeacher(String roadmapId, String userId) {
                RoadMap roadMap = RoadmapContext.getRoadmap();
                List<RoadMapAccessPermission> permissions = roadMap.getPermissions();

                RoadMapAccessPermission permission = permissions.stream()
                                .filter(p -> p.getUserId().equals(userId))
                                .findFirst()
                                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));

                if (permission.getRole() != ERole.TEACHER) {
                        throw new AppException(ErrorCode.USER_NOT_TEACHER);
                }

                permissions.remove(permission);
                roadMapRepository.save(roadMap);

                return RemoveRoadmapPermissionResponse.builder()
                                .removed(true)
                                .build();
        }

        @Override
        @CheckRoadmapOwner(roadmapIdParam = "roadmapId")
        public RemoveRoadmapPermissionResponse removeStudent(String roadmapId, String userId) {
                RoadMap roadMap = RoadmapContext.getRoadmap();
                List<RoadMapAccessPermission> permissions = roadMap.getPermissions();

                RoadMapAccessPermission permission = permissions.stream()
                                .filter(p -> p.getUserId().equals(userId))
                                .findFirst()
                                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));

                if (permission.getRole() != ERole.STUDENT) {
                        throw new AppException(ErrorCode.USER_NOT_STUDENT);
                }

                permissions.remove(permission);
                roadMapRepository.save(roadMap);

                return RemoveRoadmapPermissionResponse.builder()
                                .removed(true)
                                .build();
        }

        // ==================== Private helpers ====================

        /**
         * Resolves the current user's display name via gRPC and publishes a
         * ROADMAP_ADDED_AS_MEMBER notification to the given recipient.
         *
         * @param recipientUserId userId of the user who was added
         * @param roadmapName     name of the roadmap
         * @param role            role assigned, or null when not role-specific
         */
        private void notifyMemberAdded(String recipientUserId, String roadmapId, String roadmapName, ERole role) {
                try {
                        String currentUserId = AuthenticationUtil.getUserIdFromToken();
                        if (Objects.equals(currentUserId, recipientUserId)) {
                                return;
                        }
                        String senderName = resolveSenderName(currentUserId);
                        String roleLabel = role != null ? role.name() : "MEMBER";
                        notificationStreamPublisher.publish(
                                        NotificationEventMessage.builder()
                                                        .templateKey("ROADMAP_ADDED_AS_MEMBER")
                                                        .originService("roadmap-service")
                                                        .receiverUserId(recipientUserId)
                                                        .referenceType("ROADMAP")
                                                        .referenceId(roadmapId)
                                                        .metadata(Map.of(
                                                                        "senderName", senderName,
                                                                        "roadmapName", roadmapName,
                                                                        "role", roleLabel))
                                                        .build());
                } catch (Exception e) {
                        // Notification failure must never break the main flow
                        log.warn("Failed to send roadmap member notification to user {}: {}", recipientUserId,
                                        e.getMessage());
                }
        }

        private String resolveSenderName(String userId) {
                if (!StringUtils.hasText(userId)) {
                        return "Someone";
                }
                try {
                        UserProfileResponse profile = profileGrpcClient.getUserProfile(userId);
                        if (profile != null && profile.getFound() && StringUtils.hasText(profile.getDisplayName())) {
                                return profile.getDisplayName();
                        }
                } catch (Exception e) {
                        log.warn("Could not resolve display name for sender {}: {}", userId, e.getMessage());
                }
                return userId;
        }

}
