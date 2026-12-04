package com.techmap.classes;

import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.grpc.client.IStorageGrpcClient;
import com.techmap.roadmap.service.impl.RoadmapFileReferenceClient;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ClassResourcePlacementControllerTest {
    final MongoTemplate mongo = mock(MongoTemplate.class);
    final ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
    final RoadmapVersionService versions = mock(RoadmapVersionService.class);
    final IStorageGrpcClient storage = mock(IStorageGrpcClient.class);
    final RoadmapFileReferenceClient refs = mock(RoadmapFileReferenceClient.class);
    final ClassResourcePlacementController controller = new ClassResourcePlacementController(mongo, allocations, versions, storage, refs);
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    void setup() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher", "x"));
        when(allocations.requireTeacherAllocation("a", "teacher")).thenReturn(ClassRoadmapAllocation.builder().id("a").classId("c").roadmapId("r").build());
        when(versions.getCurrent("r")).thenReturn(RoadmapPublishedResponse.builder().nodes(List.of()).build());
    }
    ResourceNode file() { return ResourceNode.builder().title("PDF").fileId("f").kind("PDF").purpose("REFERENCE").required(false).order(0).build(); }
    @Test void storageReferenceFailureDoesNotCreatePlacement() {
        setup(); when(storage.getFileInfo("f")).thenReturn(new IStorageGrpcClient.FileInfo(true, "teacher", "application/pdf", 10, 0));
        doThrow(new IllegalStateException("storage unavailable")).when(refs).grant(eq("r"), eq("r"), eq("teacher"), anyList());
        assertThatThrownBy(() -> controller.create("c", "a", new ClassResourcePlacementController.CreateRequest("ROADMAP", null, file()))).isInstanceOf(IllegalStateException.class);
        verify(mongo, never()).insert(any(ClassResourcePlacement.class));
    }
    @Test void createsRoadmapResourcePlacementAndRegistersStorageReference() {
        setup(); when(storage.getFileInfo("f")).thenReturn(new IStorageGrpcClient.FileInfo(true, "teacher", "application/pdf", 10, 0));
        when(mongo.insert(any(ClassResourcePlacement.class))).thenAnswer(call -> call.getArgument(0));
        var response = controller.create("c", "a", new ClassResourcePlacementController.CreateRequest("ROADMAP", null, file()));
        assertThat(response.getResult().getScope()).isEqualTo("ROADMAP");
        assertThat(response.getResult().isActive()).isTrue();
        verify(refs).grant("r", "r", "teacher", List.of("f"));
        verify(mongo).insert(any(ClassResourcePlacement.class));
    }
    @Test void createsNodeResourcePlacementOnlyForPublishedNode() {
        setup();
        when(versions.getCurrent("r")).thenReturn(RoadmapPublishedResponse.builder()
                .nodes(List.of(com.techmap.roadmap.entity.Node.builder().nodeId("node-1").build())).build());
        when(storage.getFileInfo("f")).thenReturn(new IStorageGrpcClient.FileInfo(true, "teacher", "application/pdf", 10, 0));
        when(mongo.insert(any(ClassResourcePlacement.class))).thenAnswer(call -> call.getArgument(0));
        var response = controller.create("c", "a", new ClassResourcePlacementController.CreateRequest("NODE", "node-1", file()));
        assertThat(response.getResult().getScope()).isEqualTo("NODE");
        assertThat(response.getResult().getNodeId()).isEqualTo("node-1");
        verify(refs).grant("r", "r", "teacher", List.of("f"));
    }
    @Test void rejectsPlacementWhenClassDoesNotOwnAllocation() {
        setup();
        assertThatThrownBy(() -> controller.create("other-class", "a", new ClassResourcePlacementController.CreateRequest("ROADMAP", null, file()))).isInstanceOf(AppException.class);
        verify(mongo, never()).insert(any(ClassResourcePlacement.class));
    }
    @Test void removingPlacementSoftDeletesOnlyThePlacement() {
        setup();
        var placement = ClassResourcePlacement.builder().id("p1").allocationId("a").roadmapId("r").scope("ROADMAP").active(true).build();
        when(mongo.findOne(any(org.springframework.data.mongodb.core.query.Query.class), eq(ClassResourcePlacement.class))).thenReturn(placement);
        when(mongo.save(any(ClassResourcePlacement.class))).thenAnswer(call -> call.getArgument(0));
        var response = controller.remove("c", "a", "p1");
        assertThat(response.getResult().isActive()).isFalse();
        verify(mongo).save(placement);
    }
    @Test void roadmapResourceCannotBeMarkedRequiredWithoutTracking() {
        setup(); ResourceNode resource = file(); resource.setRequired(true);
        assertThatThrownBy(() -> controller.create("c", "a", new ClassResourcePlacementController.CreateRequest("ROADMAP", null, resource))).isInstanceOf(AppException.class);
        verify(mongo, never()).insert(any(ClassResourcePlacement.class));
    }
}
