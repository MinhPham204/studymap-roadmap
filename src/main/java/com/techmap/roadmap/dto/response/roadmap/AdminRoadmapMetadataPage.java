package com.techmap.roadmap.dto.response.roadmap;

import java.util.List;

public record AdminRoadmapMetadataPage(List<AdminRoadmapMetadata> content, long totalElements,
                                       int page, int size, int totalPages) {}
