package com.techmap.roadmap.service.impl;

import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.roadmap.dto.request.roadmap.NodeTrackingUpdateRequest;
import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.roadmap.enums.ENodeStatus;
import com.techmap.roadmap.mapper.RoadmapMapper;
import com.techmap.roadmap.repository.impl.RoadmapUserNodeStatusRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class NodeProgressTrackingAllocationTest {
    private final RoadmapUserNodeStatusRepository repository = mock(RoadmapUserNodeStatusRepository.class);
    private final ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
    private final NodeProgressTrackingService service = new NodeProgressTrackingService(repository, mock(RoadmapMapper.class), allocations);

    @ParameterizedTest
    @EnumSource(value = ENodeStatus.class, names = {"IN_PROGRESS", "DONE", "PENDING"})
    void classProgressUsesServerResolvedAllocationAndVersion(ENodeStatus status) {
        ClassRoadmapAllocation allocation = new ClassRoadmapAllocation();
        allocation.setId("allocation-a");
        allocation.setRoadmapId("roadmap-a");
        allocation.setRoadmapVersionId("version-3");
        when(allocations.requireLearnerAllocationForRoadmap("allocation-a", "roadmap-a", "student-a"))
                .thenReturn(allocation);
        NodeTrackingUpdateRequest request = new NodeTrackingUpdateRequest();
        request.setNodeId("node-a");
        request.setStatus(status);
        request.setAllocationId("allocation-a");

        assertThat(service.updateTracking("roadmap-a", "student-a", request)).isTrue();
        verify(repository).save(argThat(progress -> "allocation-a".equals(progress.getAllocationId())
                && "version-3".equals(progress.getRoadmapVersionId())
                && "student-a".equals(progress.getUserId()) && status == progress.getTrackingStatus()));
        verify(repository).findByUserIdAndRoadmapIdAndNodeIdAndAllocationIdAndRoadmapVersionId(
                "student-a", "roadmap-a", "node-a", "allocation-a", "version-3");
    }

    @Test
    void savesManualCompletionAsPersonalProgressWithoutAllocation() {
        NodeTrackingUpdateRequest request = new NodeTrackingUpdateRequest();
        request.setNodeId("node-a");
        request.setStatus(ENodeStatus.DONE);
        assertThat(service.updateTracking("roadmap-a", "student-a", request)).isTrue();
        verify(repository).save(argThat(progress -> progress.getTrackingStatus() == ENodeStatus.DONE
                && progress.getAllocationId() == null && "student-a".equals(progress.getUserId())));
        verifyNoInteractions(allocations);
    }

    @Test
    void legacyProgressQueriesOnlyRowsWithoutAllocation() {
        when(repository.findAllByUserIdAndRoadmapIdAndAllocationIdIsNull("student-a", "roadmap-a"))
                .thenReturn(java.util.List.of());
        service.getTracking("roadmap-a", "student-a");
        verify(repository).findAllByUserIdAndRoadmapIdAndAllocationIdIsNull("student-a", "roadmap-a");
        verify(repository, never()).findAllByUserIdAndRoadmapId("student-a", "roadmap-a");
    }

    @Test
    void historicalProgressUsesRequestedVersionAndLearnerAllocationAuthorization() {
        ClassRoadmapAllocation allocation = new ClassRoadmapAllocation();
        allocation.setId("allocation-a");
        allocation.setRoadmapId("roadmap-a");
        allocation.setRoadmapVersionId("version-2");
        when(allocations.requireHistoricalLearnerVersion("allocation-a", "roadmap-a", "version-1", "student-a"))
                .thenReturn(allocation);
        when(repository.findAllByUserIdAndRoadmapIdAndAllocationIdAndRoadmapVersionId(
                "student-a", "roadmap-a", "allocation-a", "version-1")).thenReturn(java.util.List.of());

        var response = service.getTrackingVersion("roadmap-a", "student-a", "allocation-a", "version-1");

        assertThat(response.getRoadmapVersionId()).isEqualTo("version-1");
        verify(allocations).requireHistoricalLearnerVersion("allocation-a", "roadmap-a", "version-1", "student-a");
        verify(repository).findAllByUserIdAndRoadmapIdAndAllocationIdAndRoadmapVersionId(
                "student-a", "roadmap-a", "allocation-a", "version-1");
    }
}
