package com.techmap.classes;

import com.memap.grpc.profile.UserProfileData;
import com.techmap.roadmap.grpc.client.IProfileGrpcClient;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ClassTeacherProfileTest {
    @Test
    void looksUpDistinctOwnersAndRetainsClassesWhenProfilesAreUnavailable() {
        var mongo = mock(MongoTemplate.class);
        var profiles = mock(IProfileGrpcClient.class);
        var service = new ClassService(mongo, profiles);
        when(mongo.find(any(Query.class), eq(Classroom.class)))
                .thenReturn(List.of(classroom("a", "teacher"), classroom("b", "teacher"), classroom("c", "missing")));
        var ids = List.of("teacher", "missing");
        when(profiles.getUserProfiles(ids)).thenReturn(Map.of("teacher",
                        UserProfileData.newBuilder().setDisplayName("Cô Lan").setAvatarUrl("https://example.test/avatar").build()))
                .thenThrow(new IllegalStateException("profile unavailable"));

        var classes = service.list("student");
        assertThat(classes).extracting(ClassDtos.ClassResponse::teacherProfile)
                .containsExactly(new ClassDtos.TeacherProfile("Cô Lan", "https://example.test/avatar"),
                        new ClassDtos.TeacherProfile("Cô Lan", "https://example.test/avatar"), null);
        verify(profiles).getUserProfiles(ids);
        assertThat(service.list("student")).hasSize(3).allMatch(item -> item.teacherProfile() == null);
    }

    private Classroom classroom(String id, String ownerId) {
        var classroom = new Classroom();
        classroom.setId(id);
        classroom.setOwnerId(ownerId);
        classroom.setStudents(List.of());
        return classroom;
    }
}
