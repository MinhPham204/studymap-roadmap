package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.config.aop.annotation.CheckRoadmapAccess;
import com.techmap.roadmap.config.aop.annotation.CheckRoadmapOwner;
import com.techmap.roadmap.config.aop.annotation.RequireEditAccess;
import com.techmap.roadmap.config.aop.context.RoadmapContext;
import com.techmap.roadmap.dto.request.roadmap.*;
import com.techmap.roadmap.dto.request.socket.DeleteEdgeSocketRequest;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.roadmap.dto.response.roadmap.CreateRoadMapResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapDetailResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapResponse;
import com.techmap.roadmap.dto.response.roadmap.UpdateImageResponse;
import com.techmap.roadmap.entity.*;
import com.techmap.roadmap.enums.ECreationSource;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ENodeType;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.shared.enums.ERole;
import com.techmap.roadmap.enums.ENodeStatus;
import com.techmap.roadmap.enums.EReactionContent;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.roadmap.mapper.RoadmapMapper;
import com.techmap.roadmap.repository.impl.ReactionRepository;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.repository.impl.RoadmapCategoryRepository;
import com.techmap.roadmap.repository.impl.RoadmapUserNodeStatusRepository;
import com.techmap.roadmap.messaging.NotificationEventMessage;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import com.techmap.roadmap.dto.response.payment.PlanLimitsResponse;
import com.techmap.roadmap.service.IRoadMapService;
import com.techmap.roadmap.service.PaymentRestClient;
import com.techmap.roadmap.service.StorageRestClient;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.bson.types.ObjectId;
import java.time.Instant;
import com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.cache.annotation.CacheEvict;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Transactional
public class RoadmapService implements IRoadMapService {
        RoadMapRepository roadMapRepository;
        RoadmapCategoryRepository roadmapCategoryRepository;
        RoadmapMapper roadmapMapper;
        RoadmapVersionService roadmapVersionService;
        RoadmapUserNodeStatusRepository nodeStatusRepo;
        ReactionRepository reactionRepository;
        NotificationStreamPublisher notificationStreamPublisher;
        StorageRestClient storageRestClient;
        PaymentRestClient paymentRestClient;
        MongoTemplate mongoTemplate;

        public CreateRoadMapResponse create(CreateRoadMapRequest roadmapRequest) {
                RoadMap roadMap = roadmapMapper.toRoadMap(roadmapRequest);
                // Set roadmap category
                RoadmapCategory roadmapCategory = roadmapCategoryRepository
                                .findByIdAndIsDeletedFalse(roadmapRequest.getRoadmapCategoryId())
                                .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_CATEGORY_NOT_EXIST));
                roadMap.setCategory(roadmapCategory);
                // Set owner id
                String ownerId = AuthenticationUtil.getUserIdFromToken();
                PlanLimitsResponse limits = enforceRoadmapLimit(ownerId);
                roadMap.setOwnerId(ownerId);
                roadMap.setCreationPeriodId(limits.periodId());
                // Set member permissions
                roadMap.setPermissions(buildMemberPermissions(roadmapRequest, ownerId));
                // Set tracking for current user
                String quotaOperationId = java.util.UUID.randomUUID().toString();
                if (limits.periodId() != null && !limits.periodId().isBlank()) {
                        paymentRestClient.reserveRoadmapCreation(ownerId, limits.periodId(), quotaOperationId);
                }
                try {
                RoadMap savedRoadMap = roadMapRepository.save(roadMap);

                String initialPublishEventId = new ObjectId().toHexString();
                Instant createdAt = Instant.now();
                RoadmapCategoryResponse category = RoadmapCategoryResponse.builder()
                                .id(roadmapCategory.getId()).name(roadmapCategory.getName())
                                .description(roadmapCategory.getDescription()).build();
                mongoTemplate.insert(RoadmapPublishedCurrent.builder()
                                .roadmapId(savedRoadMap.getId()).publishEventId(initialPublishEventId)
                                .name(savedRoadMap.getName()).description(savedRoadMap.getDescription())
                                .category(category).nodes(List.of()).edges(List.of()).attachments(List.of())
                                .publishedBy(ownerId).publishedAt(createdAt).checkpointSequence(0)
                                .outboxEntries(List.of(RoadmapPublishedCurrent.OutboxEntry.builder()
                                                .eventType("INITIAL_BASELINE")
                                                .publishedEventId(initialPublishEventId)
                                                .deliveryStatus("SENT").changes(List.of()).build()))
                                .build());
                mongoTemplate.insert(RoadmapDraft.builder()
                                .id(savedRoadMap.getId()).roadmapId(savedRoadMap.getId())
                                .name(savedRoadMap.getName()).description(savedRoadMap.getDescription())
                                .category(category).nodes(new ArrayList<>()).edges(new ArrayList<>())
                                .basePublishEventId(initialPublishEventId).checkpointSequence(0)
                                .updatedAt(createdAt).build());
                if (limits.periodId() != null && !limits.periodId().isBlank()) {
                        paymentRestClient.commitRoadmapCreation(ownerId, limits.periodId(), quotaOperationId);
                }

                // Build notifications while the request's authentication is available.
                String senderName = AuthenticationUtil.getUserNameFromToken();
                List<NotificationEventMessage> shareNotifications = new ArrayList<>();
                for (RoadMapAccessPermission perm : savedRoadMap.getPermissions()) {
                        shareNotifications.add(
                                        NotificationEventMessage.builder()
                                                        .templateKey("ROADMAP_SHARED")
                                                        .originService("roadmap-service")
                                                        .receiverUserId(perm.getUserId())
                                                        .referenceType("ROADMAP")
                                                        .referenceId(savedRoadMap.getId())
                                                        .metadata(Map.of(
                                                                        "roadmapName", savedRoadMap.getName(),
                                                                        "senderName", senderName,
                                                                        "role", perm.getRole().name()))
                                                        .build());
                }
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                                for (NotificationEventMessage message : shareNotifications) {
                                        try {
                                                notificationStreamPublisher.publish(message);
                                        } catch (Exception ex) {
                                                log.error("Failed to send roadmap sharing notification after create commit", ex);
                                        }
                                }
                        }
                });

                return CreateRoadMapResponse.builder().id(savedRoadMap.getId()).name(savedRoadMap.getName())
                                .description(savedRoadMap.getDescription())
                                .creationSource(savedRoadMap.getCreationSource())
                                .build();
                } catch (RuntimeException failure) {
                        if (limits.periodId() != null && !limits.periodId().isBlank()) {
                                try { paymentRestClient.releaseRoadmapCreation(ownerId, limits.periodId(), quotaOperationId); }
                                catch (RuntimeException releaseFailure) { failure.addSuppressed(releaseFailure); }
                        }
                        throw failure;
                }
        }

        @Override
        public CreateRoadMapResponse createFromAiGenerated(AIGeneratedRoadmapImportRequest roadmapRequest) {
                validateAiGraph(roadmapRequest);

                RoadmapCategory roadmapCategory = null;
                if (roadmapRequest.getRoadmapCategoryId() != null && !roadmapRequest.getRoadmapCategoryId().isBlank()) {
                        // AI output supplies a slug-style category id that may not match a real
                        // RoadmapCategory. Treat an unknown category as "uncategorized" instead of
                        // failing the whole import.
                        roadmapCategory = roadmapCategoryRepository
                                        .findByIdAndIsDeletedFalse(roadmapRequest.getRoadmapCategoryId())
                                        .orElse(null);
                }

                String ownerId = AuthenticationUtil.getUserIdFromToken();
                PlanLimitsResponse limits = enforceRoadmapLimit(ownerId);
                List<Node> nodes = roadmapRequest.getNodes().stream().map(this::toNode).toList();
                List<Edge> edges = roadmapRequest.getEdges().stream().map(this::toEdge).toList();

                RoadMap roadMap = RoadMap.builder()
                                .name(roadmapRequest.getName())
                                .description(roadmapRequest.getDescription())
                                .category(roadmapCategory)
                                .ownerId(ownerId)
                                .creationPeriodId(limits.periodId())
                                .creationSource(ECreationSource.AI_GENERATED)
                                .permissions(buildMemberPermissions(roadmapRequest, ownerId))
                                .nodes(new ArrayList<>(nodes))
                                .edges(new ArrayList<>(edges))
                                .build();

                String quotaOperationId = java.util.UUID.randomUUID().toString();
                if (limits.periodId() != null && !limits.periodId().isBlank()) {
                        paymentRestClient.reserveRoadmapCreation(ownerId, limits.periodId(), quotaOperationId);
                }
                RoadMap savedRoadMap;
                try {
                        savedRoadMap = roadMapRepository.save(roadMap);
                        seedNodeTrackingForOwner(savedRoadMap.getId(), ownerId, roadmapRequest.getNodes());
                        if (limits.periodId() != null && !limits.periodId().isBlank()) {
                                paymentRestClient.commitRoadmapCreation(ownerId, limits.periodId(), quotaOperationId);
                        }
                } catch (RuntimeException failure) {
                        if (limits.periodId() != null && !limits.periodId().isBlank()) {
                                try { paymentRestClient.releaseRoadmapCreation(ownerId, limits.periodId(), quotaOperationId); }
                                catch (RuntimeException releaseFailure) { failure.addSuppressed(releaseFailure); }
                        }
                        throw failure;
                }

                return CreateRoadMapResponse.builder()
                                .id(savedRoadMap.getId())
                                .name(savedRoadMap.getName())
                                .description(savedRoadMap.getDescription())
                                .creationSource(savedRoadMap.getCreationSource())
                                .build();
        }

        private List<RoadMapAccessPermission> buildMemberPermissions(CreateRoadMapRequest request, String ownerId) {
                Set<String> teacherIds = normalizeIds(request.getTeacherIds());
                Set<String> studentIds = normalizeIds(request.getStudentIds());

                return buildMemberPermissions(teacherIds, studentIds, ownerId);
        }

        private List<RoadMapAccessPermission> buildMemberPermissions(AIGeneratedRoadmapImportRequest request,
                        String ownerId) {
                Set<String> teacherIds = normalizeIds(request.getTeacherIds());
                Set<String> studentIds = normalizeIds(request.getStudentIds());

                return buildMemberPermissions(teacherIds, studentIds, ownerId);
        }

        private List<RoadMapAccessPermission> buildMemberPermissions(Set<String> teacherIds, Set<String> studentIds,
                        String ownerId) {

                if (StringUtils.hasText(ownerId)) {
                        teacherIds.remove(ownerId);
                        studentIds.remove(ownerId);
                }

                // Teacher roles take precedence if duplicated
                studentIds.removeAll(teacherIds);

                List<RoadMapAccessPermission> permissions = new ArrayList<>();
                for (String teacherId : teacherIds) {
                        permissions.add(RoadMapAccessPermission.builder()
                                        .userId(teacherId)
                                        .permission(ERoadMapPermission.EDIT)
                                        .role(ERole.TEACHER)
                                        .build());
                }
                for (String studentId : studentIds) {
                        permissions.add(RoadMapAccessPermission.builder()
                                        .userId(studentId)
                                        .permission(ERoadMapPermission.VIEW)
                                        .role(ERole.STUDENT)
                                        .build());
                }

                return permissions;
        }

        private void validateAiGraph(AIGeneratedRoadmapImportRequest request) {
                Set<String> nodeIds = new HashSet<>();
                for (AINodeImportRequest node : request.getNodes()) {
                        String nodeId = node.getNodeId();
                        if (!nodeIds.add(nodeId)) {
                                throw new AppException(ErrorCode.INVALID_AI_ROADMAP_PAYLOAD);
                        }

                        if (StringUtils.hasText(node.getTrackingStatus())) {
                                parseNodeStatus(node.getTrackingStatus());
                        }

                        if (StringUtils.hasText(node.getNodeType())) {
                                parseNodeType(node.getNodeType());
                        }

                        ensureStylePayloadSerializable(node.getStyle());
                }

                Set<String> edgeIds = new HashSet<>();
                for (AIEdgeImportRequest edge : request.getEdges()) {
                        if (!edgeIds.add(edge.getEdgeId())) {
                                throw new AppException(ErrorCode.INVALID_AI_ROADMAP_PAYLOAD);
                        }
                        if (!nodeIds.contains(edge.getSource()) || !nodeIds.contains(edge.getTarget())) {
                                throw new AppException(ErrorCode.INVALID_AI_ROADMAP_PAYLOAD);
                        }
                        ensureStylePayloadSerializable(edge.getStyle());
                }
        }

        private Node toNode(AINodeImportRequest request) {
                return Node.builder()
                                .nodeId(request.getNodeId())
                                .label(request.getLabel())
                                .content(request.getContent())
                                .nodeType(parseNodeType(request.getNodeType()))
                                .style(sanitizeStyleMap(request.getStyle()))
                                .build();
        }

        private Edge toEdge(AIEdgeImportRequest request) {
                return Edge.builder()
                                .edgeId(request.getEdgeId())
                                .source(request.getSource())
                                .target(request.getTarget())
                                .style(sanitizeStyleMap(request.getStyle()))
                                .build();
        }

        private void seedNodeTrackingForOwner(String roadmapId, String ownerId, List<AINodeImportRequest> nodes) {
                List<NodeProgressTracking> statuses = nodes.stream().map(node -> NodeProgressTracking.builder()
                                .nodeId(node.getNodeId())
                                .roadmapId(roadmapId)
                                .userId(ownerId)
                                .trackingStatus(parseNodeStatus(node.getTrackingStatus()))
                                .build()).toList();

                nodeStatusRepo.saveAll(statuses);
        }

        private ENodeStatus parseNodeStatus(String status) {
                if (!StringUtils.hasText(status)) {
                        return ENodeStatus.PENDING;
                }

                try {
                        return ENodeStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                        throw new AppException(ErrorCode.INVALID_AI_ROADMAP_PAYLOAD);
                }
        }

        private ENodeType parseNodeType(String nodeType) {
                if (!StringUtils.hasText(nodeType)) {
                        return null;
                }

                String normalized = nodeType.trim().toUpperCase(Locale.ROOT);
                return switch (normalized) {
                        case "TOPIC", "TOPIC_NODE" -> ENodeType.TOPIC_NODE;
                        case "NO_TOPIC", "NO_TOPIC_NODE" -> ENodeType.NO_TOPIC_NODE;
                        default -> {
                                try {
                                        yield ENodeType.valueOf(normalized);
                                } catch (IllegalArgumentException ex) {
                                        throw new AppException(ErrorCode.INVALID_AI_ROADMAP_PAYLOAD);
                                }
                        }
                };
        }

        private void ensureStylePayloadSerializable(Map<String, Object> style) {
                sanitizeStyleMap(style);
        }

        private Map<String, Object> sanitizeStyleMap(Map<String, Object> style) {
                if (style == null) {
                        return Map.of();
                }

                Map<String, Object> normalized = new LinkedHashMap<>();
                for (Map.Entry<String, Object> entry : style.entrySet()) {
                        String key = entry.getKey();
                        if (!StringUtils.hasText(key)) {
                                continue;
                        }
                        normalized.put(key, sanitizeStyleValue(entry.getValue()));
                }

                return normalized;
        }

        private Object sanitizeStyleValue(Object value) {
                if (value == null) {
                        return null;
                }
                if (value instanceof String || value instanceof Number || value instanceof Boolean) {
                        return value;
                }
                if (value instanceof Character) {
                        return value.toString();
                }
                if (value instanceof BigDecimal || value instanceof BigInteger) {
                        return value;
                }
                if (value instanceof Map<?, ?> mapValue) {
                        Map<String, Object> nested = new LinkedHashMap<>();
                        for (Map.Entry<?, ?> entry : mapValue.entrySet()) {
                                Object rawKey = entry.getKey();
                                if (!(rawKey instanceof String key) || !StringUtils.hasText(key)) {
                                        continue;
                                }
                                nested.put(key, sanitizeStyleValue(entry.getValue()));
                        }
                        return nested;
                }
                if (value instanceof List<?> listValue) {
                        List<Object> normalized = new ArrayList<>();
                        for (Object item : listValue) {
                                normalized.add(sanitizeStyleValue(item));
                        }
                        return normalized;
                }

                throw new AppException(ErrorCode.INVALID_AI_ROADMAP_PAYLOAD);
        }

        private Set<String> normalizeIds(List<String> ids) {
                if (ids == null || ids.isEmpty()) {
                        return new LinkedHashSet<>();
                }
                return ids.stream()
                                .filter(StringUtils::hasText)
                                .collect(Collectors.toCollection(LinkedHashSet::new));
        }

        @Override
        @RequireEditAccess(roadmapIdParam = "roadmapId")
        @CacheEvict(value = "roadmaps", key = "#roadmapId")
        public Boolean updateStatusOfNode(String roadmapId, NodeStatusRequest nodeStatusRequest) {
                NodeProgressTracking tracking = nodeStatusRepo
                                .findByUserIdAndRoadmapIdAndNodeIdAndAllocationIdIsNull(
                                                AuthenticationUtil.getUserIdFromToken(),
                                                roadmapId,
                                                nodeStatusRequest.getNodeId());

                if (tracking == null) {
                        throw new AppException(ErrorCode.NODE_NOT_EXISTED);
                }

                if (nodeStatusRequest.getStatus() != null) {
                        tracking.setTrackingStatus(nodeStatusRequest.getStatus());
                        nodeStatusRepo.save(tracking);
                }

                return true;
        }

        /*
         * B1: get user id in security context
         * B2: Init sort and pagable
         * B3: Get page of roadmap by page and size of page
         * B4: Convert page roadmap entity to page roadmap response
         * B5: Return list of roadmap in page response
         */
        public PageResponse<RoadmapResponse> getMyRoadMap(int page, int size,
                        String search, ECreationSource creationSource, boolean node, boolean edge) {
                String userId = AuthenticationUtil.getUserIdFromToken();
                Pageable pageable = PageRequest.of(page - 1, size);
                Page<RoadMap> pageRoadMapData;
                boolean hasSearch = StringUtils.hasText(search);
                boolean hasCreationSource = creationSource != null;
                if (hasSearch) {
                        String regex = buildNameRegex(search);
                        if (hasCreationSource) {
                                pageRoadMapData = roadMapRepository
                                                .findAllByOwnerIdAndIsDeletedFalseAndCreationSourceAndNameRegex(
                                                                userId, creationSource, regex, pageable);
                        } else {
                                pageRoadMapData = roadMapRepository.findAllByOwnerIdAndIsDeletedFalseAndNameRegex(
                                                userId, regex, pageable);
                        }
                } else if (hasCreationSource) {
                        pageRoadMapData = roadMapRepository.findAllByOwnerIdAndIsDeletedFalseAndCreationSource(
                                        userId, creationSource, pageable);
                } else {
                        pageRoadMapData = roadMapRepository.findAllByOwnerIdAndIsDeletedFalse(userId, pageable);
                }
                // b4
                List<RoadmapResponse> listRoadMapResponse = toRoadmapResponses(pageRoadMapData.getContent(), node,
                                edge);
                // b5
                return PageResponse.<RoadmapResponse>builder()
                                .currentPage(page)
                                .pageSize(size)
                                .totalPages(pageRoadMapData.getTotalPages())
                                .totalElements(pageRoadMapData.getTotalElements())
                                .data(listRoadMapResponse)
                                .build();
        }

        /*
         * Get roadmaps that user has permission to access and view
         * B1: Get user id from token
         * B2: Init pageable
         * B3: Find roadmaps where user is owner OR user has permission in the
         * permissions list
         * B4: Convert to response
         * B5: Return paginated response
         */
        public PageResponse<RoadmapResponse> getAccessibleRoadmaps(int page, int size, String search) {
                // b1
                String userId = AuthenticationUtil.getUserIdFromToken();
                // b2
                Pageable pageable = PageRequest.of(page - 1, size);
                boolean hasSearch = StringUtils.hasText(search);
                Page<RoadMap> pageRoadMapData = hasSearch
                                ? roadMapRepository.findSharedRoadmapsByName(userId, buildNameRegex(search), pageable)
                                : roadMapRepository.findSharedRoadmaps(userId, pageable);
                // b4
                List<RoadmapResponse> listRoadMapResponse = toRoadmapResponses(pageRoadMapData.getContent(), true,
                                true);
                // b5
                return PageResponse.<RoadmapResponse>builder()
                                .currentPage(page)
                                .pageSize(size)
                                .totalPages(pageRoadMapData.getTotalPages())
                                .totalElements(pageRoadMapData.getTotalElements())
                                .data(listRoadMapResponse)
                                .build();
        }

        @Override
        public PageResponse<RoadmapResponse> getPublicRoadmaps(int page, int size, String search) {
                Pageable pageable = PageRequest.of(page - 1, size);
                boolean hasSearch = StringUtils.hasText(search);
                Page<RoadMap> pageRoadMapData = hasSearch
                                ? roadMapRepository.findAllByScopeAndIsDeletedFalseAndNameRegex(
                                                EAccessStatusRoadmap.PUBLIC, buildNameRegex(search), pageable)
                                : roadMapRepository.findAllByScopeAndIsDeletedFalse(EAccessStatusRoadmap.PUBLIC,
                                                pageable);

                List<RoadmapResponse> listRoadMapResponse = toRoadmapResponses(pageRoadMapData.getContent(), false,
                                false);
                return PageResponse.<RoadmapResponse>builder()
                                .currentPage(page)
                                .pageSize(size)
                                .totalPages(pageRoadMapData.getTotalPages())
                                .totalElements(pageRoadMapData.getTotalElements())
                                .data(listRoadMapResponse)
                                .build();
        }

        @CheckRoadmapAccess(roadmapIdParam = "id")
        // @Cacheable(value = "roadmaps", key = "#id")
        public RoadmapDetailResponse getRoadmapById(String id) {

                RoadMap roadMap = RoadmapContext.getRoadmap();

                String userId = AuthenticationUtil.getUserIdFromToken();
                boolean hasVisited = nodeStatusRepo.existsNodeProgressTrackingByUserIdAndRoadmapIdAndAllocationIdIsNull(
                                userId,
                                roadMap.getId());
                if (!hasVisited) {
                        List<NodeProgressTracking> initStatuses = roadMap.getNodes().stream()
                                        .map(node -> NodeProgressTracking.builder()
                                                        .nodeId(node.getNodeId())
                                                        .roadmapId(roadMap.getId())
                                                        .userId(userId)
                                                        .trackingStatus(ENodeStatus.PENDING)
                                                        .build())
                                        .toList();

                        nodeStatusRepo.saveAll(initStatuses);
                }

                // Fetch all per-user tracking records and build a nodeId -> status lookup map
                Map<String, ENodeStatus> trackingMap = nodeStatusRepo
                                .findAllByUserIdAndRoadmapIdAndAllocationIdIsNull(userId, roadMap.getId())
                                .stream()
                                .collect(Collectors.toMap(
                                                NodeProgressTracking::getNodeId,
                                                NodeProgressTracking::getTrackingStatus));

                RoadmapDetailResponse roadmapResponse = toRoadmapDetailResponse(roadMap,
                                getTotalStarsByRoadmapIds(List.of(roadMap)));

                // Merge tracking statuses into each NodeResponse
                if (roadmapResponse.getNodes() != null) {
                        roadmapResponse.getNodes().forEach(node -> node.setTrackingStatus(
                                        trackingMap.getOrDefault(node.getNodeId(), ENodeStatus.PENDING)));
                }

                roadmapResponse.setStarred(reactionRepository.existsByUserIdAndRoadmapIdAndContentAndIsDeletedFalse(
                                userId,
                                roadMap.getId(),
                                EReactionContent.STAR));
                roadmapResponse.setPermission(RoadmapContext.getPermissionContext());
                log.info(RoadmapContext.getPermissionContext().toString());
                return roadmapResponse;
        }

        @Override
        public RoadmapDetailResponse getPublicRoadmapById(String id) {
                RoadMap roadMap = roadMapRepository.findByIdAndScopeAndIsDeletedFalse(id, EAccessStatusRoadmap.PUBLIC)
                                .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_EXISTED));

                RoadmapDetailResponse roadmapResponse = toRoadmapDetailResponse(roadMap,
                                getTotalStarsByRoadmapIds(List.of(roadMap)));
                roadmapResponse.setStarred(false);

                var published = roadmapVersionService.getCurrent(id);
                roadmapResponse.setName(published.name());
                roadmapResponse.setDescription(published.description());
                roadmapResponse.setNodes(roadmapMapper.toNodeResponseList(published.nodes()));
                roadmapResponse.setEdges(published.edges());
                roadmapResponse.setCategory(published.category());

                if (roadmapResponse.getNodes() != null) {
                        roadmapResponse.getNodes().forEach(node -> {
                                if (node.getTrackingStatus() == null) {
                                        node.setTrackingStatus(ENodeStatus.PENDING);
                                }
                        });
                }

                return roadmapResponse;
        }

        private RoadmapDetailResponse toRoadmapDetailResponse(RoadMap roadMap,
                        Map<String, Integer> totalStarsByRoadmapId) {
                RoadmapDetailResponse response = roadmapMapper.toRoadmapDetailResponse(roadMap);
                response.setTotalStar(totalStarsByRoadmapId.getOrDefault(roadMap.getId(), 0));
                return response;
        }

        private List<RoadmapResponse> toRoadmapResponses(List<RoadMap> roadMaps, boolean includeNodes,
                        boolean includeEdges) {
                Map<String, Integer> totalStarsByRoadmapId = getTotalStarsByRoadmapIds(roadMaps);
                List<String> roadmapIds = roadMaps.stream()
                                .map(RoadMap::getId)
                                .filter(StringUtils::hasText)
                                .toList();
                Set<String> publishedRoadmapIds = roadmapIds.isEmpty() ? Set.of()
                                : mongoTemplate.find(Query.query(Criteria.where("roadmapId").in(roadmapIds)),
                                                RoadmapPublishedCurrent.class)
                                                .stream()
                                                .filter(this::hasExplicitPublish)
                                                .map(RoadmapPublishedCurrent::getRoadmapId)
                                                .collect(Collectors.toSet());
                return roadMaps.stream()
                                .map(roadMap -> toRoadmapResponse(roadMap, includeNodes, includeEdges,
                                                totalStarsByRoadmapId, publishedRoadmapIds.contains(roadMap.getId())))
                                .toList();
        }

        private boolean hasExplicitPublish(RoadmapPublishedCurrent published) {
                return published != null && published.getOutboxEntries() != null && published.getOutboxEntries().stream()
                                .anyMatch(entry -> StringUtils.hasText(entry.getPublishRequestId()));
        }

        private boolean hasExplicitPublish(String roadmapId) {
                return hasExplicitPublish(mongoTemplate.findById(roadmapId, RoadmapPublishedCurrent.class));
        }

        private RoadmapResponse toRoadmapResponse(RoadMap roadMap, boolean includeNodes, boolean includeEdges,
                        Map<String, Integer> totalStarsByRoadmapId, boolean hasPublished) {
                RoadmapResponse response = roadmapMapper.toRoadmapResponse(roadMap);
                response.setTotalStar(totalStarsByRoadmapId.getOrDefault(roadMap.getId(), 0));
                response.setHasPublished(hasPublished);
                if (!includeNodes) {
                        response.setNodes(null);
                }
                if (!includeEdges) {
                        response.setEdges(null);
                }
                return response;
        }

        private Map<String, Integer> getTotalStarsByRoadmapIds(List<RoadMap> roadMaps) {
                List<String> roadmapIds = roadMaps.stream()
                                .map(RoadMap::getId)
                                .filter(StringUtils::hasText)
                                .toList();

                if (roadmapIds.isEmpty()) {
                        return Collections.emptyMap();
                }

                return reactionRepository
                                .countActiveReactionsByRoadmapIdsAndContent(roadmapIds, EReactionContent.STAR.name())
                                .stream()
                                .collect(Collectors.toMap(
                                                ReactionRepository.RoadmapReactionCountProjection::getRoadmapId,
                                                count -> Math.toIntExact(count.getTotalStar())));
        }

        private PlanLimitsResponse enforceRoadmapLimit(String ownerId) {
                PlanLimitsResponse limits = paymentRestClient.getPlanLimits();
                if (limits.maxRoadmaps() == -1) {
                        return limits;
                }
                long count = limits.periodId() == null || limits.periodId().isBlank()
                        ? roadMapRepository.countByOwnerIdAndIsDeletedFalse(ownerId)
                        : roadMapRepository.countByOwnerIdAndCreationPeriodId(ownerId, limits.periodId());
                if (count >= limits.maxRoadmaps()) {
                        throw new AppException(ErrorCode.ROADMAP_LIMIT_EXCEEDED);
                }
                return limits;
        }

        private String buildNameRegex(String keyword) {
                if (!StringUtils.hasText(keyword)) {
                        return ".*";
                }
                return ".*" + Pattern.quote(keyword) + ".*";
        }

        @CheckRoadmapOwner(roadmapIdParam = "roadmapId")
        @CacheEvict(value = "roadmaps", key = "#roadmapId")
        public Boolean deleteRoadMap(String roadmapId) {
                RoadMap roadMap = RoadmapContext.getRoadmap();
                if (roadMap.getResources() != null) {
                        roadMap.getResources().stream()
                                .filter(r -> r.getFileId() != null)
                                .forEach(r -> storageRestClient.deleteFile(r.getFileId()));
                }
                roadMapRepository.softDelete(roadMap);
                return true;
        }

        @Override
        @RequireEditAccess(roadmapIdParam = "request.roadmapId")
        @CacheEvict(value = "roadmaps", key = "#request.roadmapId")
        public Boolean deleteAEdgeOfRoadmap(DeleteEdgeSocketRequest request) {
                RoadMap roadMap = RoadmapContext.getRoadmap();
                roadMap.getEdges().removeIf(e -> Objects.equals(e.getEdgeId(), request.getEdgeId()));
                roadMapRepository.save(roadMap);
                return true;
        }

        @Override
        @RequireEditAccess(roadmapIdParam = "roadmapId")
        @CacheEvict(value = "roadmaps", key = "#roadmapId")
        public Boolean deleteANodeOfRoadmap(String roadmapId, String nodeId) {
                RoadMap roadMap = RoadmapContext.getRoadmap();
                roadMap.getNodes().removeIf(n -> Objects.equals(n.getNodeId(), nodeId));
                roadMapRepository.save(roadMap);
                return true;
        }

        /*
         * s1: Get roadmap by id, if not exist throw error
         * s2: check access — only owner or group members with EDIT permission can
         * update
         * s3: get nodes in roadmap and find by id in request. If Node exist => update,
         * if node doesn't exist, add new
         * s4: update
         * s5: return
         */
        @Override
        @RequireEditAccess(roadmapIdParam = "roadmapId")
        @CacheEvict(value = "roadmaps", key = "#roadmapId")
        public Boolean updateANodeOfRoadmap(String roadmapId, NodeRequest nodeRequest) {
                RoadMap roadMap = RoadmapContext.getRoadmap();
                List<Node> nodes = roadMap.getNodes();
                if (nodes == null) {
                        nodes = new ArrayList<>();
                }

                Optional<Node> nodeOpt = nodes.stream()
                                .filter(n -> Objects.equals(n.getNodeId(), nodeRequest.getNodeId()))
                                .findFirst();

                if (nodeOpt.isPresent()) {
                        Node node = nodeOpt.get();
                        Optional.ofNullable(nodeRequest.getLabel()).ifPresent(node::setLabel);
                        Optional.ofNullable(nodeRequest.getContent()).ifPresent(node::setContent);
                        Optional.ofNullable(nodeRequest.getStyle()).ifPresent(node::setStyle);
                        Optional.ofNullable(nodeRequest.getResources()).ifPresent(node::setResources);
                        Optional.ofNullable(nodeRequest.getNodeType()).ifPresent(node::setNodeType);
                } else {
                        Node newNode = Node.builder()
                                        .nodeId(nodeRequest.getNodeId())
                                        .label(nodeRequest.getLabel())
                                        .content(nodeRequest.getContent())
                                        .style(nodeRequest.getStyle())
                                        .nodeType(nodeRequest.getNodeType())
                                        .build();
                        if (nodeRequest.getResources() != null)
                                newNode.setResources(nodeRequest.getResources());
                        nodes.add(newNode);
                }

                roadMap.setNodes(nodes);
                roadMapRepository.save(roadMap);
                return true;
        }

        /*
         * s1: Get roadmap by id, if not exist throw error
         * s2: check access — only owner or group members with EDIT permission can
         * update
         * s3: get edges in roadmap and find by id in request. If edge exist => update,
         * if edge doesn't exist, add new
         * s4: update
         * s5: return
         */
        @Override
        @RequireEditAccess(roadmapIdParam = "roadmapId")
        @CacheEvict(value = "roadmaps", key = "#roadmapId")
        public Boolean updateAEdgeOfRoadmap(String roadmapId, EdgeRequest edgeRequest) {
                RoadMap roadMap = RoadmapContext.getRoadmap();
                List<Edge> edges = roadMap.getEdges();

                Optional<Edge> edgeOpt = edges.stream()
                                .filter(e -> Objects.equals(e.getEdgeId(), edgeRequest.getEdgeId()))
                                .findFirst();

                if (edgeOpt.isPresent()) {
                        Edge edge = edgeOpt.get();
                        Optional.ofNullable(edgeRequest.getTarget()).ifPresent(edge::setTarget);
                        Optional.ofNullable(edgeRequest.getSource()).ifPresent(edge::setSource);
                        Optional.ofNullable(edgeRequest.getStyle()).ifPresent(edge::setStyle);
                } else {
                        Edge newEdge = Edge.builder()
                                        .edgeId(edgeRequest.getEdgeId())
                                        .target(edgeRequest.getTarget())
                                        .source(edgeRequest.getSource())
                                        .style(edgeRequest.getStyle())
                                        .build();
                        edges.add(newEdge);
                }

                roadMap.setEdges(edges);
                roadMapRepository.save(roadMap);
                return true;
        }

        @Override
        @RequireEditAccess(roadmapIdParam = "roadmapId")
        @CacheEvict(value = "roadmaps", key = "#roadmapId")
        public Boolean updateInfomationOfRoadmap(String roadmapId, RoadmapInfoRequest roadmapInfoRequest) {
                RoadMap roadMap = RoadmapContext.getRoadmap();

                Optional.ofNullable(roadmapInfoRequest.getName()).ifPresent(roadMap::setName);
                Optional.ofNullable(roadmapInfoRequest.getDescription()).ifPresent(roadMap::setDescription);

                RoadmapCategory roadmapCategory = roadmapCategoryRepository
                                .findByIdAndIsDeletedFalse(roadmapInfoRequest.getRoadmapCategoryId())
                                .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_CATEGORY_NOT_EXIST));
                roadMap.setCategory(roadmapCategory);

                roadMapRepository.save(roadMap);
                return true;
        }

        @Override
        @CheckRoadmapOwner(roadmapIdParam = "roadmapId")
        @CacheEvict(value = "roadmaps", key = "#roadmapId")
        public RoadmapResponse updateRoadmapScope(String roadmapId, EAccessStatusRoadmap scope) {
                RoadMap roadMap = RoadmapContext.getRoadmap();
                roadMap.setScope(scope == EAccessStatusRoadmap.PUBLIC ? EAccessStatusRoadmap.PUBLIC
                                : EAccessStatusRoadmap.GROUP);
                roadMapRepository.save(roadMap);
                return toRoadmapResponse(roadMap, false, false, getTotalStarsByRoadmapIds(List.of(roadMap)),
                                hasExplicitPublish(roadMap.getId()));
        }

        @Override
        @CheckRoadmapOwner(roadmapIdParam = "roadmapId")
        public List<RoadMapAccessPermission> getAllPermissionOfRoadmap(String roadmapId) {
                RoadMap roadMap = RoadmapContext.getRoadmap();
                return roadMap.getPermissions();
        }

        @Override
        @CacheEvict(value = "roadmaps", key = "#roadmapId")
        public UpdateImageResponse updateImageOfRoadmap(String roadmapId, UpdateRoadmapImageRequest request) {
                RoadMap roadMap = roadMapRepository.findById(roadmapId)
                                .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_EXISTED));

                roadMap.setImageUrl(request.imageUrl());
                roadMapRepository.save(roadMap);

                return new UpdateImageResponse(roadMap.getImageUrl());
        }

        @Override
        public PageResponse<RoadmapResponse> getRoadmapByUserId(String userId, int page, int size, String search,
                        ECreationSource creationSource, boolean node, boolean edge) {
                Pageable pageable = PageRequest.of(page - 1, size);
                Page<RoadMap> pageRoadMapData;
                boolean hasSearch = StringUtils.hasText(search);
                boolean hasCreationSource = creationSource != null;
                if (hasSearch) {
                        String regex = buildNameRegex(search);
                        if (hasCreationSource) {
                                pageRoadMapData = roadMapRepository
                                                .findAllByOwnerIdAndIsDeletedFalseAndCreationSourceAndNameRegex(
                                                                userId, creationSource, regex, pageable);
                        } else {
                                pageRoadMapData = roadMapRepository.findAllByOwnerIdAndIsDeletedFalseAndNameRegex(
                                                userId, regex, pageable);
                        }
                } else if (hasCreationSource) {
                        pageRoadMapData = roadMapRepository.findAllByOwnerIdAndIsDeletedFalseAndCreationSource(
                                        userId, creationSource, pageable);
                } else {
                        pageRoadMapData = roadMapRepository.findAllByOwnerIdAndIsDeletedFalse(userId, pageable);
                }
                // b4
                List<RoadmapResponse> listRoadMapResponse = toRoadmapResponses(pageRoadMapData.getContent(), node,
                                edge);
                // b5
                return PageResponse.<RoadmapResponse>builder()
                                .currentPage(page)
                                .pageSize(size)
                                .totalPages(pageRoadMapData.getTotalPages())
                                .totalElements(pageRoadMapData.getTotalElements())
                                .data(listRoadMapResponse)
                                .build();
        }

}
