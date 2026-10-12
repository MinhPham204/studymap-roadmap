package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.dto.request.roadmapcategory.CreateRoadmapCategoryRequest;
import com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryResponse;
import com.techmap.roadmap.entity.RoadmapCategory;
import com.techmap.roadmap.mapper.RoadmapCategoryMapper;
import com.techmap.roadmap.repository.impl.RoadmapCategoryRepository;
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
    RoadmapCategoryMapper roadmapCategoryMapper;

    @Override
    public List<RoadmapCategoryResponse> getAllRoadmapCategory(String categoryName) {
        List<RoadmapCategory> roadmapCategories;
        if (StringUtils.hasText(categoryName)) {
            roadmapCategories = roadmapCategoryRepository
                    .findAllByIsDeletedFalseAndNameContainingIgnoreCase(categoryName.trim());
        } else {
            roadmapCategories = roadmapCategoryRepository.findAllByIsDeletedFalse();
        }

        return roadmapCategories.stream()
                .map(roadmapCategoryMapper::toRoadmapCategoryResponse)
                .toList();
    }

    @Override
    public Boolean createRoadmapCategory(CreateRoadmapCategoryRequest request) {
        RoadmapCategory roadmapCategory = roadmapCategoryRepository.save(RoadmapCategory.builder()
                .name(request.getName().trim())
                .description(request.getDescription().trim())
                .build());
        return roadmapCategory != null;
    }

    @Override
    public RoadmapCategoryResponse updateRoadmapCategory(String roadmapCategoryId,
            CreateRoadmapCategoryRequest request) {
        RoadmapCategory roadmapCategory = getActiveCategoryById(roadmapCategoryId);
        roadmapCategory.setName(request.getName().trim());
        roadmapCategory.setDescription(request.getDescription().trim());
        return roadmapCategoryMapper.toRoadmapCategoryResponse(roadmapCategoryRepository.save(roadmapCategory));
    }

    @Override
    public Boolean deleteRoadmapCategory(String roadmapCategoryId) {
        RoadmapCategory roadmapCategory = getActiveCategoryById(roadmapCategoryId);
        roadmapCategory.setIsDeleted(true);
        roadmapCategoryRepository.save(roadmapCategory);
        return true;
    }

    @Override
    public RoadmapCategoryResponse findRoadmapCategoryById(String roadmapCategoryId) {
        return roadmapCategoryMapper.toRoadmapCategoryResponse(getActiveCategoryById(roadmapCategoryId));
    }

    private RoadmapCategory getActiveCategoryById(String roadmapCategoryId) {
        return roadmapCategoryRepository.findByIdAndIsDeletedFalse(roadmapCategoryId)
                .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_CATEGORY_NOT_EXIST));
    }
}
