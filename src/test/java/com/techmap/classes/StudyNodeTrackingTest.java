package com.techmap.classes;

import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.roadmap.enums.ENodeStatus;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StudyNodeTrackingTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final ClassAllocationService allocations = mock(ClassAllocationService.class);
    private final PublishedVersionService versions = mock(PublishedVersionService.class);
    private final StudyProgressService service = new StudyProgressService(mongo, allocations, versions,
            mock(StudyPlanService.class), mock(StudyEvidenceService.class), mock(ClassService.class));
    @BeforeEach void setup() {
        var a = new ClassAllocation();
        a.setId("a2"); a.setClassId("c2"); a.setRoadmapId("r1"); a.setVersionId("v2");
        a.setVersionContents(java.util.Map.of("v1", List.of(), "v2", List.of()));
        when(allocations.access("c2", "a2", "student", true)).thenReturn(a);
        var version = new PublishedVersion(); version.setRoadmapId("r1");
        version.setNodes(List.of(Node.builder().nodeId("n1").build()));
        when(versions.require("v2")).thenReturn(version);
    }
    @Test void writesOnlyTheAuthenticatedStudentsAllocationAndVersion() {
        assertThat(service.track("c2", "a2", "v2", "n1", ENodeStatus.DONE, "student").trackingStatus())
                .isEqualTo(ENodeStatus.DONE);
        var query = ArgumentCaptor.forClass(Query.class);
        var update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).upsert(query.capture(), update.capture(), eq(NodeProgressTracking.class));
        assertThat(query.getValue().getQueryObject()).containsEntry("userId", "student")
                .containsEntry("allocationId", "a2").containsEntry("roadmapVersionId", "v2").containsEntry("nodeId", "n1");
        assertThat(update.getValue().getUpdateObject().get("$set", org.bson.Document.class))
                .containsEntry("trackingStatus", ENodeStatus.DONE);
        verifyNoMoreInteractions(mongo);
    }
    @Test void readsOnlyPersonalTrackingInTheAuthorizedAllocation() {
        when(mongo.find(any(Query.class), eq(NodeProgressTracking.class))).thenReturn(
                List.of(NodeProgressTracking.builder().nodeId("n1").trackingStatus(ENodeStatus.DONE).build()));
        assertThat(service.tracking("c2", "a2", "v2", "student")).singleElement()
                .satisfies(node -> assertThat(node.trackingStatus()).isEqualTo(ENodeStatus.DONE));
        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(query.capture(), eq(NodeProgressTracking.class));
        assertThat(query.getValue().getQueryObject()).containsEntry("allocationId", "a2")
                .containsEntry("roadmapVersionId", "v2").containsEntry("userId", "student");
    }
    @Test void doesNotWriteAnOldPublication() {
        assertThatThrownBy(() -> service.track("c2", "a2", "v1", "n1", ENodeStatus.DONE, "student"))
                .isInstanceOf(AppException.class);
        verifyNoInteractions(mongo);
    }
    @Test void doesNotWriteANodeOutsideThePublication() {
        assertThatThrownBy(() -> service.track("c2", "a2", "v2", "other-node", ENodeStatus.DONE, "student"))
                .isInstanceOf(AppException.class);
        verifyNoInteractions(mongo);
    }
    @Test void revokedClassAccessPreventsReadingAndWriting() {
        when(allocations.access("c2", "a2", "student", true)).thenThrow(new AppException(ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.tracking("c2", "a2", "v2", "student")).isInstanceOf(AppException.class);
        assertThatThrownBy(() -> service.track("c2", "a2", "v2", "n1", ENodeStatus.DONE, "student"))
                .isInstanceOf(AppException.class);
        verifyNoInteractions(mongo);
    }
}
