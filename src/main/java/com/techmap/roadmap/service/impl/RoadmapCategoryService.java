package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.dto.request.roadmapcategory.CreateRoadmapCategoryRequest;
import com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryResponse;
import com.techmap.roadmap.entity.RoadmapCategory;
import com.techmap.roadmap.entity.RoadmapCategoryGroup;
import com.techmap.roadmap.repository.impl.RoadmapCategoryGroupRepository;
import com.techmap.roadmap.repository.impl.RoadmapCategoryRepository;
import com.techmap.roadmap.audit.AdminAuditOutboxWriter;
import com.techmap.roadmap.service.IRoadmapCategoryService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Transactional
public class RoadmapCategoryService implements IRoadmapCategoryService {
    RoadmapCategoryRepository roadmapCategoryRepository;
    RoadmapCategoryGroupRepository groupRepository;
    AdminAuditOutboxWriter auditOutbox;

    @Override
    public List<RoadmapCategoryResponse> getAllRoadmapCategory(String categoryName) {
        List<RoadmapCategory> roadmapCategories;
        if (StringUtils.hasText(categoryName)) {
            roadmapCategories = roadmapCategoryRepository
                    .findAllByIsDeletedFalseAndNameContainingIgnoreCase(categoryName.trim());
        } else {
            roadmapCategories = roadmapCategoryRepository.findAllByIsDeletedFalse();
        }

        return roadmapCategories.stream().map(this::response).toList();
    }

    @Override
    public Boolean createRoadmapCategory(CreateRoadmapCategoryRequest request, String actor) {
        RoadmapCategoryGroup group = activeGroup(request.getGroupId());
        RoadmapCategory roadmapCategory = roadmapCategoryRepository.save(RoadmapCategory.builder()
                .name(request.getName().trim())
                .description(request.getDescription().trim())
                .groupId(group.getId())
                .build());
        auditOutbox.write("roadmap.category.create." + roadmapCategory.getId(), actor, roadmapCategory.getId(),
                "ROADMAP_CATEGORY_CREATE", java.util.Map.of(), categoryState(roadmapCategory));
        return roadmapCategory != null;
    }

    @Override
    public RoadmapCategoryResponse updateRoadmapCategory(String roadmapCategoryId,
            CreateRoadmapCategoryRequest request, String actor) {
        RoadmapCategory roadmapCategory = getActiveCategoryById(roadmapCategoryId);
        RoadmapCategoryGroup group = activeGroup(request.getGroupId());
        var before = categoryState(roadmapCategory);
        roadmapCategory.setName(request.getName().trim());
        roadmapCategory.setDescription(request.getDescription().trim());
        roadmapCategory.setGroupId(group.getId());
        RoadmapCategory saved = roadmapCategoryRepository.save(roadmapCategory);
        auditOutbox.write("roadmap.category.update." + saved.getId() + "." + java.util.UUID.randomUUID(), actor, saved.getId(),
                "ROADMAP_CATEGORY_UPDATE", before, categoryState(saved));
        return response(saved);
    }

    @Override
    public Boolean deleteRoadmapCategory(String roadmapCategoryId, String actor) {
        RoadmapCategory roadmapCategory = getActiveCategoryById(roadmapCategoryId);
        var before = categoryState(roadmapCategory);
        roadmapCategory.setIsDeleted(true);
        roadmapCategoryRepository.save(roadmapCategory);
        auditOutbox.write("roadmap.category.delete." + roadmapCategoryId + "." + java.util.UUID.randomUUID(),
                actor, roadmapCategoryId, "ROADMAP_CATEGORY_DELETE", before, categoryState(roadmapCategory));
        return true;
    }

    @Override
    public RoadmapCategoryResponse findRoadmapCategoryById(String roadmapCategoryId) {
        return response(getActiveCategoryById(roadmapCategoryId));
    }

    private RoadmapCategoryResponse response(RoadmapCategory category) {
        RoadmapCategoryGroup group = category.getGroupId() == null ? null
                : groupRepository.findByIdAndIsDeletedFalse(category.getGroupId()).orElse(null);
        return RoadmapCategoryResponse.builder().id(category.getId()).name(category.getName())
                .description(category.getDescription()).groupId(group == null ? RoadmapCategoryGroupService.LEGACY_GROUP_ID : group.getId())
                .groupName(group == null ? "Chưa phân nhóm" : group.getName()).build();
    }

    private RoadmapCategoryGroup activeGroup(String groupId) {
        if (!StringUtils.hasText(groupId)) throw new IllegalArgumentException("A category group is required.");
        return groupRepository.findByIdAndIsDeletedFalse(groupId.trim())
                .orElseThrow(() -> new IllegalArgumentException("Category group not found."));
    }

    private RoadmapCategory getActiveCategoryById(String roadmapCategoryId) {
        return roadmapCategoryRepository.findByIdAndIsDeletedFalse(roadmapCategoryId)
                .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_CATEGORY_NOT_EXIST));
    }

    private java.util.Map<String, Object> categoryState(RoadmapCategory category) {
        return java.util.Map.of("categoryId", category.getId(), "name", category.getName(),
                "description", category.getDescription() == null ? "" : category.getDescription(),
                "groupId", category.getGroupId() == null ? "" : category.getGroupId());
    }
}
