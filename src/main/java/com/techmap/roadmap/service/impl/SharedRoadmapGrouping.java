package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.dto.response.roadmap.RoadmapResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapSourceResponse;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Turns direct shares and class assignment rows into one shared list item per roadmap. */
final class SharedRoadmapGrouping {

    private SharedRoadmapGrouping() {
    }

    private static final Comparator<RoadmapSourceResponse> SOURCE_ORDER = Comparator
            .comparing(RoadmapSourceResponse::getClassName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
            .thenComparing(RoadmapSourceResponse::getAllocationId, Comparator.nullsLast(Comparator.naturalOrder()));

    /** Describes a directly shared item as a source of itself. */
    static RoadmapSourceResponse directSource(RoadmapResponse item) {
        return RoadmapSourceResponse.builder().kind(RoadmapSourceResponse.Kind.DIRECT)
                .publishedAvailable(item.isHasPublished()).progress(item.getProgress()).build();
    }

    /**
     * @param direct   one row per directly shared roadmap
     * @param assigned one row per class assignment, each carrying its own source; Published metadata only
     */
    static List<RoadmapResponse> group(List<RoadmapResponse> direct, List<RoadmapResponse> assigned) {
        Map<String, RoadmapResponse> directById = new LinkedHashMap<>();
        direct.forEach(item -> directById.put(item.getId(), item));
        Map<String, List<RoadmapResponse>> assignedById = new LinkedHashMap<>();
        assigned.forEach(row -> assignedById.computeIfAbsent(row.getId(), id -> new ArrayList<>()).add(row));

        List<RoadmapResponse> items = new ArrayList<>();
        assignedById.forEach((id, rows) -> items.add(merge(rows, directById.remove(id))));
        directById.values().forEach(item -> {
            item.setSources(List.of(directSource(item)));
            items.add(item);
        });
        return items;
    }

    private static RoadmapResponse merge(List<RoadmapResponse> rows, RoadmapResponse direct) {
        List<RoadmapSourceResponse> sources = new ArrayList<>(rows.stream()
                .filter(row -> row.getSources() != null)
                .flatMap(row -> row.getSources().stream()).sorted(SOURCE_ORDER).toList());
        Instant updated = rows.stream().map(RoadmapResponse::getUpdatedAt).filter(Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(null);
        // The shared part always comes from a class row, so a learner never sees Draft metadata here.
        RoadmapResponse item = rows.getFirst();
        item.setUpdatedAt(updated);
        item.setNodes(null);
        item.setEdges(null);
        if (direct != null) {
            sources.add(directSource(direct));
            item.setPermission(direct.getPermission());
            item.setTotalStar(direct.getTotalStar());
        }
        item.setSources(List.copyOf(sources));
        if (sources.size() > 1) {
            item.setClassId(null);
            item.setClassName(null);
            item.setAllocationId(null);
            item.setProgress(null);
        }
        return item;
    }
}
