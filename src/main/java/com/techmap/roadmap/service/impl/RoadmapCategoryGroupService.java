package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.dto.request.roadmapcategory.RoadmapCategoryGroupRequest;
import com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryGroupResponse;
import com.techmap.roadmap.entity.RoadmapCategoryGroup;
import com.techmap.roadmap.repository.impl.RoadmapCategoryGroupRepository;
import com.techmap.roadmap.repository.impl.RoadmapCategoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class RoadmapCategoryGroupService {
    public static final String LEGACY_GROUP_ID = "__ungrouped__";
    private final RoadmapCategoryGroupRepository groups;
    private final RoadmapCategoryRepository categories;

    @Transactional(readOnly = true)
    public List<RoadmapCategoryGroupResponse> list() {
        List<RoadmapCategoryGroupResponse> result = new java.util.ArrayList<>(groups.findAllByIsDeletedFalseOrderByNameAsc().stream().map(this::response).toList());
        long legacyCount = categories.countByIsDeletedFalseAndGroupIdIsNull();
        if (legacyCount > 0) result.add(RoadmapCategoryGroupResponse.builder().id(LEGACY_GROUP_ID).name("Chưa phân nhóm").categoryCount(legacyCount).build());
        return result;
    }

    public RoadmapCategoryGroupResponse create(RoadmapCategoryGroupRequest request) {
        String name = request.getName().trim();
        if (groups.findByNameIgnoreCase(name).isPresent()) throw new IllegalArgumentException("A category group with this name already exists.");
        return response(groups.save(RoadmapCategoryGroup.builder().name(name).build()));
    }

    public RoadmapCategoryGroupResponse update(String id, RoadmapCategoryGroupRequest request) {
        RoadmapCategoryGroup group = active(id);
        String name = request.getName().trim();
        if (groups.findByNameIgnoreCaseAndIsDeletedFalse(name).filter(other -> !other.getId().equals(id)).isPresent()) throw new IllegalArgumentException("A category group with this name already exists.");
        group.setName(name);
        return response(groups.save(group));
    }

    public void delete(String id) {
        RoadmapCategoryGroup group = active(id);
        if (!categories.findAllByIsDeletedFalseAndGroupId(id).isEmpty()) throw new IllegalArgumentException("Move or delete the group's categories before deleting this group.");
        group.setIsDeleted(true);
        groups.save(group);
    }

    public RoadmapCategoryGroup active(String id) {
        return groups.findByIdAndIsDeletedFalse(id).orElseThrow(() -> new IllegalArgumentException("Category group not found."));
    }

    private RoadmapCategoryGroupResponse response(RoadmapCategoryGroup group) {
        return RoadmapCategoryGroupResponse.builder().id(group.getId()).name(group.getName())
                .categoryCount(categories.countByIsDeletedFalseAndGroupId(group.getId())).build();
    }
}
