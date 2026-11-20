package com.techmap.classes;

import com.techmap.roadmap.grpc.client.IProfileGrpcClient;
import com.techmap.shared.exception.AppException;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ClassBannerTest {
    @Test void persistsBannerAndReturnsItThroughCreateListAndDetail() {
        var mongo = mock(MongoTemplate.class);
        var service = new ClassService(mongo, mock(IProfileGrpcClient.class));
        when(mongo.insert(any(Classroom.class))).thenAnswer(call -> call.getArgument(0));
        var created = service.create(new ClassDtos.SaveRequest("Math", "", null, null, null, "mathematics"), "teacher");
        assertThat(created.bannerId()).isEqualTo("mathematics");
        var saved = org.mockito.ArgumentCaptor.forClass(Classroom.class);
        verify(mongo).insert(saved.capture());
        assertThat(saved.getValue().getBannerId()).isEqualTo("mathematics");
        when(mongo.find(any(Query.class), eq(Classroom.class))).thenReturn(List.of(saved.getValue()));
        when(mongo.findById(created.classId(), Classroom.class)).thenReturn(saved.getValue());
        assertThat(service.list("teacher").getFirst().bannerId()).isEqualTo("mathematics");
        assertThat(service.detail(created.classId(), "teacher").bannerId()).isEqualTo("mathematics");
    }

    @Test void acceptsLegacyRequestAndRejectsUnknownBannerBeforeWriting() {
        var mongo = mock(MongoTemplate.class);
        var service = new ClassService(mongo, mock(IProfileGrpcClient.class));
        when(mongo.insert(any(Classroom.class))).thenAnswer(call -> call.getArgument(0));
        assertThat(service.create(new ClassDtos.SaveRequest("Legacy", ""), "teacher").bannerId()).isNull();
        clearInvocations(mongo);
        assertThatThrownBy(() -> service.create(new ClassDtos.SaveRequest("Bad", "", null, null, null,
                "https://external.test/image.png"), "teacher")).isInstanceOf(AppException.class);
        verifyNoInteractions(mongo);
    }
}
