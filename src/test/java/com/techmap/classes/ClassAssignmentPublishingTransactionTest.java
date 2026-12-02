package com.techmap.classes;

import com.mongodb.client.MongoClients;
import com.techmap.learning.entity.Assignment;
import com.techmap.learning.enums.EAssignmentType;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

class ClassAssignmentPublishingTransactionTest {
    @Test
    void publishesToTheIntendedAudienceAndRollsBackPartialFailures() {
        String uri = System.getenv("CLASS_ASSIGNMENT_TEST_MONGO_URI");
        assumeTrue(uri != null && !uri.isBlank());
        String database = "class_assignment_test_" + UUID.randomUUID().toString().replace("-", "");
        try (var client = MongoClients.create(uri)) {
            try {
                var mongo = new MongoTemplate(client, database);
                var versions = mock(RoadmapVersionService.class);
                when(versions.getCurrent("roadmap")).thenReturn(RoadmapPublishedResponse.builder().name("Java").build());
                var allocations = new ClassRoadmapAllocationService(mongo, mock(RoadMapRepository.class), versions);
                var placements = spy(new ClassActivityPlacementService(mongo, allocations, versions));
                var target = new ClassAssignmentPublishingService(mongo, allocations, placements, versions);
                var manager = new MongoTransactionManager(mongo.getMongoDatabaseFactory());
                var proxy = new ProxyFactory(target);
                proxy.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
                var service = (ClassAssignmentPublishingService) proxy.getProxy();
                var inGroup = new Classroom.Student("group-student", "In group", Instant.now());
                var outside = new Classroom.Student("other-student", "Outside group", Instant.now());
                var classroom = new Classroom();
                classroom.setId("class"); classroom.setOwnerId("teacher"); classroom.setName("Java class");
                classroom.setStudents(List.of(inGroup, outside));
                mongo.insert(classroom);
                var group = new ClassGroup();
                group.setId("group"); group.setClassId("class"); group.setName("Group A"); group.setMembers(List.of(inGroup));
                mongo.insert(group);
                var start = Instant.parse("2026-01-01T00:00:00Z");
                var due = Instant.parse("2030-01-01T00:00:00Z");
                mongo.insert(ClassRoadmapAllocation.builder().id("group-allocation").classId("class").roadmapId("roadmap")
                        .groupId("group").startAt(start).updatedAt(start).build());
                mongo.insert(ClassRoadmapAllocation.builder().id("whole-allocation").classId("class").roadmapId("roadmap")
                        .startAt(start).updatedAt(start).build());
                var content = new ClassAssignmentPublishingService.Content("Reflection", "Write a reply", EAssignmentType.TEXT_SUBMISSION, due);
                var draft = service.save("class", "group-allocation", new ClassAssignmentPublishingService.SaveRequest(null, null, content), "teacher");
                assertThat(service.workspace("class", "group-allocation", "teacher").drafts()).containsExactly(draft);
                assertThat(allocations.learningItems("class", "group-allocation", "group-student")).isEmpty();

                UUID operation = UUID.randomUUID();
                var publicationRequest = new ClassAssignmentPublishingService.PublishRequest(operation, UUID.fromString(draft.id()), 0L, content);
                var result = service.publish("class", "group-allocation", publicationRequest, "teacher");
                assertThat(service.publish("class", "group-allocation", publicationRequest, "teacher")).isEqualTo(result);
                assertThat(allocations.learningItems("class", "group-allocation", "group-student")).singleElement().satisfies(item -> {
                    assertThat(item.logicalActivityId()).isEqualTo(result.logicalActivityId());
                    assertThat(item.effectiveDeadlineAt()).isEqualTo(due);
                });
                assertThatThrownBy(() -> allocations.learningItems("class", "group-allocation", "other-student")).isInstanceOf(AppException.class);
                assertThat(service.workspace("class", "group-allocation", "teacher").drafts()).isEmpty();
                assertThatThrownBy(() -> service.publish("class", "group-allocation",
                        new ClassAssignmentPublishingService.PublishRequest(operation, null, null, content), "teacher")).isInstanceOf(AppException.class);
                assertThatThrownBy(() -> service.publish("class", "whole-allocation", publicationRequest, "other-teacher")).isInstanceOf(AppException.class);

                var tooEarly = new ClassAssignmentPublishingService.Content("Early", "", EAssignmentType.TEXT_SUBMISSION, start.minusSeconds(1));
                assertThatThrownBy(() -> service.publish("class", "whole-allocation",
                        new ClassAssignmentPublishingService.PublishRequest(UUID.randomUUID(), null, null, tooEarly), "teacher")).isInstanceOf(AppException.class);
                doThrow(new IllegalStateException("placement write failed")).when(placements).place(eq("class"), eq("whole-allocation"), any(), eq("teacher"));
                var wholeRequest = new ClassAssignmentPublishingService.PublishRequest(UUID.randomUUID(), null, null, content);
                assertThatThrownBy(() -> service.publish("class", "whole-allocation", wholeRequest, "teacher")).isInstanceOf(IllegalStateException.class);
                assertThat(mongo.count(new Query(), Assignment.class)).isEqualTo(1);
                assertThat(allocations.learningItems("class", "whole-allocation", "other-student")).isEmpty();
                doCallRealMethod().when(placements).place(eq("class"), eq("whole-allocation"), any(), eq("teacher"));
                service.publish("class", "whole-allocation", wholeRequest, "teacher");
                assertThat(allocations.learningItems("class", "whole-allocation", "other-student")).hasSize(1);
            } finally {
                client.getDatabase(database).drop();
            }
        }
    }
}
