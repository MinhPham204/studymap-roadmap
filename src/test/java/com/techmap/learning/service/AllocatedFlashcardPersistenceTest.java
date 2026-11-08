package com.techmap.learning.service;

import com.mongodb.ConnectionString;
import com.mongodb.client.MongoClients;
import com.techmap.learning.entity.FlashcardSet;
import com.techmap.learning.entity.FlashcardStudySession;
import com.techmap.learning.repository.FlashcardStudySessionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.repository.support.MongoRepositoryFactory;

import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "FLASHCARD_TEST_MONGO_URI", matches = ".+")
class AllocatedFlashcardPersistenceTest {
    @Test
    void mongoSeparatesAllocationAndUnscopedSessionsAndPersistsFrozenCards() {
        var uri = new ConnectionString(System.getenv("FLASHCARD_TEST_MONGO_URI"));
        String database = uri.getDatabase();
        String prefix = "codex_flashcard_";
        if (database == null || !database.startsWith(prefix)) throw new IllegalArgumentException("A dedicated test database is required");
        UUID.fromString(database.substring(prefix.length()));
        try (var client = MongoClients.create(uri)) {
            var mongo = new MongoTemplate(client, database);
            if (!mongo.getDb().listCollectionNames().into(new java.util.ArrayList<>()).isEmpty())
                throw new IllegalArgumentException("The test database must be empty");
            try {
                var repository = new MongoRepositoryFactory(mongo).getRepository(FlashcardStudySessionRepository.class);
                var cards = FlashcardSet.builder().title("Frozen")
                        .cards(List.of(FlashcardSet.Card.builder().id("card").frontContent("Original").backContent("Back").orderIndex(0).build())).build();
                cards.setId("set");
                var olderGlobal = FlashcardStudySession.builder().setId("set").studentId("test-student").build();
                olderGlobal.setCreatedAt(java.time.LocalDateTime.now().minusDays(1));
                repository.save(olderGlobal);
                var latestGlobal = FlashcardStudySession.builder().setId("set").studentId("test-student").build();
                latestGlobal.setCreatedAt(java.time.LocalDateTime.now());
                var global = repository.save(latestGlobal);
                var first = repository.save(FlashcardStudySession.builder().setId("set").studentId("test-student")
                        .allocationId("a1").roadmapId("roadmap").setSnapshot(cards).build());
                var second = repository.save(FlashcardStudySession.builder().setId("set").studentId("test-student")
                        .allocationId("a2").roadmapId("roadmap").setSnapshot(cards).build());
                cards.getCards().getFirst().setFrontContent("Changed source");

                assertThat(repository.findBySetIdAndStudentId("set", "test-student")).extracting(FlashcardStudySession::getId)
                        .containsExactlyInAnyOrder(olderGlobal.getId(), global.getId());
                assertThat(repository.findFirstBySetIdAndStudentIdAndAllocationIdAndStatusOrderByCreatedAtDesc(
                        "set", "test-student", "a1", FlashcardStudySession.Status.IN_PROGRESS).orElseThrow().getId()).isEqualTo(first.getId());
                assertThat(repository.findBySetIdAndStudentIdAndAllocationId("set", "test-student", "a2"))
                        .extracting(FlashcardStudySession::getId).containsExactly(second.getId());
                var restored = repository.findByIdAndStudentId(first.getId(), "test-student").orElseThrow();
                assertThat(restored.getSetSnapshot().getCards().getFirst().getId()).isEqualTo("card");
                assertThat(restored.getSetSnapshot().getCards().getFirst().getFrontContent()).isEqualTo("Original");
                assertThat(repository.findFirstBySetIdAndStudentIdAndStatusOrderByCreatedAtDesc(
                        "set", "test-student", FlashcardStudySession.Status.IN_PROGRESS).orElseThrow().getId()).isEqualTo(global.getId());
            } finally {
                mongo.getDb().drop();
            }
        }
    }
}
