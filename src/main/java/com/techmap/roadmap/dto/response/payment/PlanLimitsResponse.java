package com.techmap.roadmap.dto.response.payment;

public record PlanLimitsResponse(int maxRoadmaps, int storageGb, String periodId, long uploadBytesPerPeriod) {
    public PlanLimitsResponse(int maxRoadmaps, int storageGb) {
        this(maxRoadmaps, storageGb, null, (long) storageGb * 1_073_741_824L);
    }
    public PlanLimitsResponse(int maxRoadmaps, int storageGb, String periodId) {
        this(maxRoadmaps, storageGb, periodId, (long) storageGb * 1_073_741_824L);
    }
}
