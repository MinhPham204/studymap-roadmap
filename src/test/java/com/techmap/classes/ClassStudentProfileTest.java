package com.techmap.classes;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.memap.grpc.profile.UserProfileData;
import com.techmap.roadmap.grpc.client.IProfileGrpcClient;
import com.techmap.shared.exception.AppException;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ClassStudentProfileTest {
    private Classroom classroom() {
        var c = new Classroom(); c.setId("class"); c.setOwnerId("teacher");
        c.setStudents(List.of(new Classroom.Student("s1", "Same name", Instant.now()),
                new Classroom.Student("s2", "Same name", Instant.now())));
        return c;
    }
    @Test void matchesAvatarsByIdInOneBatchAndFiltersUnrelatedProfiles() throws Exception {
        var mongo = mock(MongoTemplate.class); var profiles = mock(IProfileGrpcClient.class);
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom());
        when(profiles.getUserProfiles(List.of("teacher", "s1", "s2"))).thenReturn(Map.of(
                "s2", UserProfileData.newBuilder().setDisplayName("Same name").setAvatarUrl("/s2.png").setEmail("private@example.test").setRole("ADMIN").build(),
                "s1", UserProfileData.newBuilder().setDisplayName("Same name").setAvatarUrl("/s1.png").build(),
                "outside", UserProfileData.newBuilder().setAvatarUrl("/outside.png").build()));
        var result = new ClassService(mongo, profiles).detail("class", "s1");
        assertThat(result.studentProfiles()).containsOnlyKeys("s1", "s2");
        assertThat(result.studentProfiles().get("s1").avatarUrl()).isEqualTo("/s1.png");
        assertThat(result.studentProfiles().get("s2").avatarUrl()).isEqualTo("/s2.png");
        verify(profiles).getUserProfiles(List.of("teacher", "s1", "s2"));
        verifyNoMoreInteractions(profiles);
        assertThat(new ObjectMapper().findAndRegisterModules().writeValueAsString(result))
                .doesNotContain("private@example.test", "ADMIN", "enrollmentId", "outside.png");
    }
    @Test void preservesRosterWhenProfilesAreMissingOrUnavailable() {
        var mongo = mock(MongoTemplate.class); var profiles = mock(IProfileGrpcClient.class);
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom());
        when(profiles.getUserProfiles(anyList())).thenReturn(Map.of()).thenThrow(new IllegalStateException("Unavailable"));
        var service = new ClassService(mongo, profiles);
        for (int i = 0; i < 2; i++) {
            var result = service.detail("class", "teacher");
            assertThat(result.students()).hasSize(2);
            assertThat(result.studentProfiles()).isEmpty();
        }
    }
    @Test void checksClassAccessBeforeLookingUpProfiles() {
        var mongo = mock(MongoTemplate.class); var profiles = mock(IProfileGrpcClient.class);
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom());
        assertThatThrownBy(() -> new ClassService(mongo, profiles).detail("class", "outside")).isInstanceOf(AppException.class);
        verifyNoInteractions(profiles);
    }
}
