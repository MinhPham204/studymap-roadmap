package com.techmap.learning.entity;

/** Server-derived context. Never accept this object from learner request bodies. */
public record LearningScope(String classId, String allocationId, String versionId, String contentId) {
    public String instanceId() { return allocationId + ":" + versionId + ":" + contentId; }
}
