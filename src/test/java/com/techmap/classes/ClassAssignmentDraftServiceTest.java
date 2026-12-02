package com.techmap.classes;

import com.techmap.learning.enums.EAssignmentType;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ClassAssignmentDraftServiceTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
    private final ClassActivityPlacementService placements = mock(ClassActivityPlacementService.class);
    private final RoadmapVersionService versions = mock(RoadmapVersionService.class);
    private final ClassAssignmentPublishingService service = new ClassAssignmentPublishingService(mongo, allocations, placements, versions);
    private final ClassAssignmentPublishingService.Content content =
            new ClassAssignmentPublishingService.Content("Exercise", "Write a response", EAssignmentType.TEXT_SUBMISSION, null);

    @BeforeEach
    void setUp() {
        when(allocations.requireTeacherAllocation("allocation", "teacher")).thenReturn(
                ClassRoadmapAllocation.builder().id("allocation").classId("class").roadmapId("roadmap").build());
    }

    @Test
    void savesAndReopensDraftWithinOwningAllocation() {
        when(mongo.insert(any(ClassAssignmentPublishingService.Draft.class))).thenAnswer(call -> call.getArgument(0));
        var saved = service.save("class", "allocation", new ClassAssignmentPublishingService.SaveRequest(null, null, content), "teacher");
        var classroom = new Classroom();
        classroom.setName("Java");
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom);
        when(versions.getCurrent("roadmap")).thenReturn(RoadmapPublishedResponse.builder().name("Intro").build());
        when(mongo.find(any(Query.class), eq(ClassAssignmentPublishingService.Draft.class))).thenReturn(List.of(saved));

        var workspace = service.workspace("class", "allocation", "teacher");
        assertThat(workspace.drafts()).containsExactly(saved);
        assertThat(workspace.destination().audience()).isEqualTo("Whole class");
        assertThat(saved.revision()).isZero();
        verify(mongo).find(argThat((Query query) -> query.getQueryObject().get("ownerId").equals("teacher")
                && query.getQueryObject().get("allocationId").equals("allocation")), eq(ClassAssignmentPublishingService.Draft.class));
        verifyNoInteractions(placements);
    }

    @Test
    void rejectsStaleRevisionAndConcurrentDraftUpdate() {
        UUID id = UUID.randomUUID();
        var saved = new ClassAssignmentPublishingService.Draft(id.toString(), "allocation", "teacher", 1, content, Instant.now(), null);
        when(mongo.findOne(any(Query.class), eq(ClassAssignmentPublishingService.Draft.class))).thenReturn(saved);
        assertThatThrownBy(() -> service.save("class", "allocation", new ClassAssignmentPublishingService.SaveRequest(id, 0L, content), "teacher"))
                .isInstanceOfSatisfying(AppException.class, error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.CLASS_ALLOCATION_CONFLICT));
        assertThatThrownBy(() -> service.save("class", "allocation", new ClassAssignmentPublishingService.SaveRequest(id, 1L, content), "teacher"))
                .isInstanceOfSatisfying(AppException.class, error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.CLASS_ALLOCATION_CONFLICT));
        verify(mongo).findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(ClassAssignmentPublishingService.Draft.class));
    }

    @Test
    void rejectsWrongClassAndActorsWithoutOwnershipBeforeReadingDrafts() {
        when(allocations.requireTeacherAllocation(eq("allocation"), argThat(actor -> actor != null && !actor.equals("teacher"))))
                .thenThrow(new AppException(ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.workspace("other-class", "allocation", "teacher")).isInstanceOf(AppException.class);
        assertThatThrownBy(() -> service.workspace("class", "allocation", "student")).isInstanceOf(AppException.class);
        assertThatThrownBy(() -> service.save("class", "allocation", new ClassAssignmentPublishingService.SaveRequest(null, null, content), "other-teacher"))
                .isInstanceOf(AppException.class);
        verifyNoInteractions(mongo);
    }
}
