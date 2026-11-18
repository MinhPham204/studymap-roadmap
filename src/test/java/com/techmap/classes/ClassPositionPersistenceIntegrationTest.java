package com.techmap.classes;

import com.mongodb.client.*;
import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.entity.*;
import com.techmap.learning.repository.*;
import com.techmap.learning.service.*;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.repository.support.MongoRepositoryFactory;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Fixtures are written only to the UUID database below; this is not browser acceptance. */
@EnabledIfEnvironmentVariable(named = "C1_TEST_MONGO_URI", matches = ".+")
class ClassPositionPersistenceIntegrationTest {
    MongoClient client;
    MongoTemplate mongo;

    @AfterEach void cleanup() {
        if (mongo != null) {
            if (!mongo.getDb().getName().startsWith("c2_positions_")) throw new IllegalStateException("Unsafe test database");
            mongo.getDb().drop();
        }
        if (client != null) client.close();
    }

    @Test void scopesPersistAcrossReloadAndSnapshotSurvivesSourceEditsWithoutRevivingAccess() {
        client = MongoClients.create(System.getenv("C1_TEST_MONGO_URI"));
        mongo = new MongoTemplate(client, "c2_positions_" + UUID.randomUUID().toString().replace("-", ""));
        var factory = new MongoRepositoryFactory(mongo);
        var sets = factory.getRepository(FlashcardSetRepository.class);
        var sessions = factory.getRepository(FlashcardStudySessionRepository.class);
        new com.techmap.learning.migration.FlashcardAllocationIndexMigration(mongo).apply();
        var roadmaps = mock(RoadMapRepository.class);
        var versions = mock(RoadmapVersionService.class);
        when(versions.getCurrent("roadmap")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap").name("Roadmap")
                .attachments(List.of("one", "two").stream().map(position -> RoadmapActivityAttachment.builder()
                        .logicalActivityId(position).nodeId("node-" + position).assetId("set").assetType(RoadmapActivityAttachment.AssetType.FLASHCARD).build()).toList()).build());
        var allocations = new ClassRoadmapAllocationService(mongo, roadmaps, versions);
        var placements = new ClassActivityPlacementService(mongo, allocations, versions);
        var service = new FlashcardService(sets, sessions, roadmaps, mock(RoadmapAssetMutationGuard.class),
                mock(AssetDuplicateRequestService.class), mongo, versions, allocations, placements);
        var source = FlashcardSet.builder().title("Original").teacherId("teacher").roadmapId("roadmap").visible(true)
                .cards(List.of(FlashcardSet.Card.builder().id("card").frontContent("Q").backContent("Original answer").orderIndex(0).build())).build();
        source.setId("set"); sets.save(source);
        for (String id : List.of("a", "b")) {
            Classroom classroom = new Classroom(); classroom.setId("class-" + id); classroom.setOwnerId("teacher");
            classroom.setStudents(List.of(new Classroom.Student("student", "Student", Instant.now()))); mongo.insert(classroom);
            if (id.equals("a")) {
                ClassGroup group = new ClassGroup(); group.setId("group-a"); group.setClassId(classroom.getId()); group.setMembers(classroom.getStudents()); mongo.insert(group);
            }
            mongo.insert(ClassRoadmapAllocation.builder().id(id).classId(classroom.getId()).roadmapId("roadmap")
                    .groupId(id.equals("a") ? "group-a" : null)
                    .activityDeadlines(Map.of("one", Instant.parse("2020-01-01T00:00:00Z"), "two", Instant.parse("2030-01-01T00:00:00Z"))).build());
        }
        var first = service.startSession("set", "student", "a", "one");
        var second = service.startSession("set", "student", "a", "two");
        var otherClass = service.startSession("set", "student", "b", "one");
        assertThat(Set.of(first.getId(), second.getId(), otherClass.getId())).hasSize(3);
        assertThatThrownBy(() -> mongo.insert(FlashcardStudySession.builder().setId("set").studentId("student").allocationId("a").logicalActivityId("one").build()))
                .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        assertThat(service.startSession("set", "student", "a", "one").getId()).isEqualTo(first.getId());
        assertThatThrownBy(() -> service.startSession("set", "student", "a")).isInstanceOf(RuntimeException.class);
        source.setTitle("Edited"); source.getCards().getFirst().setBackContent("Edited answer"); sets.save(source);
        assertThat(service.getSession(first.getId(), "student").getFlashcardSet().getCards().getFirst().getBackContent()).isEqualTo("Original answer");
        service.rateCard(first.getId(), "card", FlashcardDtos.RateCardRequest.builder().rating(FlashcardStudySession.Rating.REMEMBERED).currentIndex(0).build(), "student");
        assertThat(service.completeSession(first.getId(), "student").getLate()).isTrue();
        assertThat(service.getSession(second.getId(), "student").getProgress()).isEmpty();
        assertThat(service.getSession(otherClass.getId(), "student").getStatus()).isEqualTo(FlashcardStudySession.Status.IN_PROGRESS);
        ClassGroup group = mongo.findById("group-a", ClassGroup.class); group.setMembers(List.of()); mongo.save(group);
        assertThatThrownBy(() -> service.getSession(first.getId(), "student")).isInstanceOf(com.techmap.shared.exception.AppException.class);
        assertThat(service.getSession(otherClass.getId(), "student").getProgress()).isEmpty();
        var future = mongo.findById("b", ClassRoadmapAllocation.class); future.setStartAt(Instant.parse("2030-01-01T00:00:00Z")); mongo.save(future);
        assertThatThrownBy(() -> service.startSession("set", "student", "b", "two")).isInstanceOf(com.techmap.shared.exception.AppException.class);
    }
}
