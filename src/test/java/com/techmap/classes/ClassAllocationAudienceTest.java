package com.techmap.classes;

import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.time.Instant;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ClassAllocationAudienceTest {
    final MongoTemplate mongo = mock(MongoTemplate.class);
    final Classroom classroom = new Classroom();
    final Classroom.Student original = new Classroom.Student("student", "Student", Instant.parse("2026-11-01T00:00:00Z"));
    final ClassRoadmapAllocation allocation = ClassRoadmapAllocation.builder().classId("class").groupId("group").build();

    ClassAllocationAudienceTest() {
        classroom.setId("class"); classroom.setStudents(List.of(original));
        ClassGroup group = new ClassGroup(); group.setId("group"); group.setClassId("class"); group.setMembers(List.of(original));
        when(mongo.findById("group", ClassGroup.class)).thenReturn(group);
    }

    @Test void groupAccessRequiresTheCurrentEnrollment() {
        assertThat(ClassAllocationAudience.includes(mongo, allocation, classroom, "student")).isTrue();
        classroom.setStudents(List.of(new Classroom.Student("student", "Student", original.joinedAt())));
        assertThat(ClassAllocationAudience.includes(mongo, allocation, classroom, "student")).isFalse();
        assertThat(ClassAllocationAudience.recipients(mongo, allocation, classroom)).isEmpty();
    }

    @Test void leaveRemovalAndDeletedOrForeignGroupGrantNoAccess() {
        classroom.setStudents(List.of());
        assertThat(ClassAllocationAudience.includes(mongo, allocation, classroom, "student")).isFalse();
        classroom.setStudents(List.of(original));
        when(mongo.findById("group", ClassGroup.class)).thenReturn(null);
        assertThat(ClassAllocationAudience.includes(mongo, allocation, classroom, "student")).isFalse();
        ClassGroup foreign = new ClassGroup(); foreign.setClassId("other"); foreign.setMembers(List.of(original));
        when(mongo.findById("group", ClassGroup.class)).thenReturn(foreign);
        assertThat(ClassAllocationAudience.includes(mongo, allocation, classroom, "student")).isFalse();
    }

    @Test void wholeClassAccessStillRequiresCurrentMembership() {
        allocation.setGroupId(null);
        assertThat(ClassAllocationAudience.includes(mongo, allocation, classroom, "student")).isTrue();
        assertThat(ClassAllocationAudience.includes(mongo, allocation, classroom, "outsider")).isFalse();
        assertThat(ClassAllocationAudience.recipients(mongo, allocation, classroom)).containsExactly(original);
    }

    @Test void legacyGroupUsesJoinedAtOnlyWhenBothEnrollmentsLackIdentity() {
        Classroom.Student legacy = new Classroom.Student("student", "Student", original.joinedAt(), null);
        classroom.setStudents(List.of(legacy));
        ClassGroup group = new ClassGroup(); group.setClassId("class"); group.setMembers(List.of(legacy));
        when(mongo.findById("group", ClassGroup.class)).thenReturn(group);
        assertThat(ClassAllocationAudience.includes(mongo, allocation, classroom, "student")).isTrue();
        classroom.setStudents(List.of(original));
        assertThat(ClassAllocationAudience.includes(mongo, allocation, classroom, "student")).isFalse();
    }
}
