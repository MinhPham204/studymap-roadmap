package com.techmap.classes;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Versioned by referenceType=CLASS_ALLOCATION; only identifiers, never private class content. */
public record ClassAllocationReference(String classId, String allocationId, String roadmapId) {
    private static final ObjectMapper JSON = new ObjectMapper();
    public static String encode(ClassRoadmapAllocation allocation) {
        try {
            return JSON.writeValueAsString(new ClassAllocationReference(allocation.getClassId(), allocation.getId(), allocation.getRoadmapId()));
        } catch (JsonProcessingException failure) { throw new IllegalStateException("Cannot encode allocation notification reference", failure); }
    }
}
