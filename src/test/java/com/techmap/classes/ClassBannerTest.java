package com.techmap.classes;

import com.techmap.roadmap.grpc.client.IProfileGrpcClient;
import com.techmap.shared.exception.AppException;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ClassBannerTest {
    @Test void persistsBannerAndReturnsItThroughCreateListAndDetail() {
        var mongo = mock(MongoTemplate.class);
        var service = new ClassService(mongo, mock(IProfileGrpcClient.class));
        when(mongo.insert(any(Classroom.class))).thenAnswer(call -> call.getArgument(0));
        var created = service.create(new ClassDtos.SaveRequest("Math", "", null, null, null, "mathematics", "teal"), "teacher");
        assertThat(created.bannerId()).isEqualTo("mathematics");
        assertThat(created.classColor()).isEqualTo("teal");
        var saved = org.mockito.ArgumentCaptor.forClass(Classroom.class);
        verify(mongo).insert(saved.capture());
        assertThat(saved.getValue().getBannerId()).isEqualTo("mathematics");
        assertThat(saved.getValue().getClassColor()).isEqualTo("teal");
        when(mongo.find(any(Query.class), eq(Classroom.class))).thenReturn(List.of(saved.getValue()));
        when(mongo.findById(created.classId(), Classroom.class)).thenReturn(saved.getValue());
        assertThat(service.list("teacher").getFirst()).satisfies(row -> {
            assertThat(row.bannerId()).isEqualTo("mathematics");
            assertThat(row.classColor()).isEqualTo("teal");
        });
        assertThat(service.detail(created.classId(), "teacher").classColor()).isEqualTo("teal");
    }

    @Test void acceptsLegacyRequestAndRejectsUnknownBannerBeforeWriting() {
        var mongo = mock(MongoTemplate.class);
        var service = new ClassService(mongo, mock(IProfileGrpcClient.class));
        when(mongo.insert(any(Classroom.class))).thenAnswer(call -> call.getArgument(0));
        var legacy = service.create(new ClassDtos.SaveRequest("Legacy", ""), "teacher");
        assertThat(legacy.bannerId()).isNull();
        assertThat(legacy.classColor()).isEqualTo("blue");
        clearInvocations(mongo);
        assertThatThrownBy(() -> service.create(new ClassDtos.SaveRequest("Bad", "", null, null, null,
                "https://external.test/image.png"), "teacher")).isInstanceOf(AppException.class);
        verifyNoInteractions(mongo);
    }

    @Test void persistsPresetClassColorAndRejectsUnknownColorBeforeWriting() {
        var mongo = mock(MongoTemplate.class);
        var service = new ClassService(mongo, mock(IProfileGrpcClient.class));
        when(mongo.insert(any(Classroom.class))).thenAnswer(call -> call.getArgument(0));

        var created = service.create(new ClassDtos.SaveRequest("Math", "", null, null, null, null, "teal"), "teacher");
        assertThat(created.classColor()).isEqualTo("teal");
        var saved = org.mockito.ArgumentCaptor.forClass(Classroom.class);
        verify(mongo).insert(saved.capture());
        assertThat(saved.getValue().getClassColor()).isEqualTo("teal");

        clearInvocations(mongo);
        assertThatThrownBy(() -> service.create(new ClassDtos.SaveRequest("Bad", "", null, null, null, null, "#fff"), "teacher"))
                .isInstanceOf(AppException.class);
        verifyNoInteractions(mongo);
    }

    @Test void editStoresClassColorInTheOptimisticSettingsMutation() {
        var mongo = mock(MongoTemplate.class);
        var classroom = new Classroom();
        classroom.setId("class-1"); classroom.setOwnerId("teacher"); classroom.setName("Math");
        classroom.setDescription(""); classroom.setClassColor("blue"); classroom.setJoinCode("join-code");
        classroom.setSettingsRevision(0L);
        var service = new ClassService(mongo, mock(IProfileGrpcClient.class));
        when(mongo.findById("class-1", Classroom.class)).thenReturn(classroom);
        var captured = org.mockito.ArgumentCaptor.forClass(Update.class);
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(Classroom.class)))
                .thenAnswer(call -> {
                    Update update = call.getArgument(1);
                    var set = update.getUpdateObject().get("$set", org.bson.Document.class);
                    classroom.setClassColor(set.getString("classColor"));
                    classroom.setName(set.getString("name"));
                    classroom.setDescription(set.getString("description"));
                    return classroom;
                });

        var saved = service.edit("class-1", new ClassDtos.SaveRequest("Math", "", null,
                java.util.UUID.randomUUID().toString(), 0L, null, "violet"), "teacher");

        verify(mongo).findAndModify(any(Query.class), captured.capture(), any(FindAndModifyOptions.class), eq(Classroom.class));
        assertThat(captured.getValue().getUpdateObject().get("$set", org.bson.Document.class).getString("classColor"))
                .isEqualTo("violet");
        assertThat(saved.classColor()).isEqualTo("violet");
    }
}
