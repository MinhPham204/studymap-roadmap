package com.techmap.learning.mylearning;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.techmap.classes.*;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.*;
import com.techmap.roadmap.enums.*;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.*;
import java.util.*;
import org.junit.jupiter.api.*;

class MyLearningAccessTest {
    RoadMapRepository roadmaps=mock(RoadMapRepository.class);
    RoadmapVersionService versions=mock(RoadmapVersionService.class);
    ClassRoadmapAllocationService allocations=mock(ClassRoadmapAllocationService.class);
    MyLearningAccess access=new MyLearningAccess(roadmaps,versions,allocations);
    RoadMap roadmap;
    @BeforeEach void setup() {
        roadmap=new RoadMap();roadmap.setOwnerId("owner");
        when(roadmaps.findByIdAndIsDeletedFalse("r")).thenReturn(Optional.of(roadmap));
        when(versions.getCurrent("r")).thenReturn(RoadmapPublishedResponse.builder().name("Roadmap").publishEventId("event").nodes(List.of(Node.builder().nodeId("n").label("Node").build())).build());
    }
    void denied(Runnable action,ErrorCode code){assertEquals(code,assertThrows(AppException.class,action::run).getErrorCode());}
    @Test void ownerReadsPublishedNode(){var source=access.load("owner","r",null);assertEquals("event",source.published().publishEventId());assertEquals("Node",access.node(source,"n").getLabel());}
    @Test void explicitViewAndEditGranted(){for(var permission:List.of(ERoadMapPermission.VIEW,ERoadMapPermission.EDIT)){roadmap.setPermissions(List.of(RoadMapAccessPermission.builder().userId("student").permission(permission).build()));assertEquals("Roadmap",access.load("student","r",null).published().name());}}
    @Test void ownerEntryDoesNotGrantOwnership(){roadmap.setPermissions(List.of(RoadMapAccessPermission.builder().userId("other").permission(ERoadMapPermission.OWNER).build()));denied(()->access.load("other","r",null),ErrorCode.CANNOT_ACCESS_RESOURCE);verifyNoInteractions(versions);}
    @Test void publicAllowed(){roadmap.setScope(EAccessStatusRoadmap.PUBLIC);assertNotNull(access.load("student","r",null));}
    @Test void publicRevocationBlocksPersonalAccessAndRestorationReusesPublishedSource() {
        roadmap.setScope(EAccessStatusRoadmap.PUBLIC);
        assertEquals("event", access.load("student", "r", null).published().publishEventId());
        roadmap.setScope(EAccessStatusRoadmap.GROUP);
        denied(() -> access.load("student", "r", null), ErrorCode.CANNOT_ACCESS_RESOURCE);
        roadmap.setScope(EAccessStatusRoadmap.PUBLIC);
        assertEquals("event", access.load("student", "r", null).published().publishEventId());
        verify(versions, times(2)).getCurrent("r");
    }
    @Test void groupWithoutPermissionDenied(){denied(()->access.load("student","r",null),ErrorCode.CANNOT_ACCESS_RESOURCE);verifyNoInteractions(versions);}
    @Test void allocationAllowsLearnerWithoutDirectPermission(){when(allocations.requireLearnerAllocationForRoadmap("a","r","student")).thenReturn(ClassRoadmapAllocation.builder().classId("class").build());assertEquals("class",access.load("student","r","a").classId());}
    @Test void wrongAllocationDenied(){when(allocations.requireLearnerAllocationForRoadmap("bad","r","student")).thenThrow(new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE));denied(()->access.load("student","r","bad"),ErrorCode.CANNOT_ACCESS_RESOURCE);verifyNoInteractions(versions);}
    @Test void deletedRoadmapUnavailable(){denied(()->access.load("owner","deleted",null),ErrorCode.ROADMAP_NOT_EXISTED);}
    @Test void noPublishedUnavailable(){when(versions.getCurrent("r")).thenThrow(new AppException(ErrorCode.ROADMAP_VERSION_NOT_FOUND));denied(()->access.load("owner","r",null),ErrorCode.ROADMAP_VERSION_NOT_FOUND);}
    @Test void missingNodeRejected(){denied(()->access.node(access.load("owner","r",null),"missing"),ErrorCode.RESOURCE_NOT_FOUND);}
}
