package com.techmap.classes;

import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class StudentClassLeaderboardServiceTest {
    @Test
    void disabledLeaderboardCannotBeReadEvenByAClassMember() {
        var mongo = mock(MongoTemplate.class);
        var allocations = mock(ClassRoadmapAllocationService.class);
        var versions = mock(RoadmapVersionService.class);
        var classroom = new Classroom();
        classroom.setId("class-1");
        classroom.setStudentLeaderboardEnabled(false);
        classroom.setStudents(List.of(new Classroom.Student("student-1", "Student", null)));
        when(mongo.findById("class-1", Classroom.class)).thenReturn(classroom);

        var service = new StudentClassLeaderboardService(mongo, allocations, versions);
        assertThatThrownBy(() -> service.get("class-1", "student-1", StudentClassLeaderboardService.Mode.PROGRESS))
                .isInstanceOf(AppException.class);
        verifyNoInteractions(allocations, versions);
    }

    @Test
    void nonMembersCannotReadLeaderboard() {
        var mongo = mock(MongoTemplate.class);
        var allocations = mock(ClassRoadmapAllocationService.class);
        var versions = mock(RoadmapVersionService.class);
        var classroom = new Classroom();
        classroom.setId("class-1");
        classroom.setStudentLeaderboardEnabled(true);
        classroom.setStudents(List.of(new Classroom.Student("student-1", "Student", null)));
        when(mongo.findById("class-1", Classroom.class)).thenReturn(classroom);

        var service = new StudentClassLeaderboardService(mongo, allocations, versions);
        assertThatThrownBy(() -> service.get("class-1", "stranger", StudentClassLeaderboardService.Mode.PROGRESS))
                .isInstanceOf(AppException.class);
        verifyNoInteractions(allocations, versions);
    }
}
