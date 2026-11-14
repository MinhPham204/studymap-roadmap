package com.techmap.learning.community;

/** Review state of a post (or of a pending revision). Legacy documents without a value count as APPROVED. */
public enum CommunityModerationStatus { PENDING, APPROVED, REJECTED }
