package com.techmap.roadmap.service.impl;

import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;

import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringJUnitConfig(AdminRoadmapOverviewServiceIT.Config.class)
class AdminRoadmapOverviewServiceIT {
    private static final Instant UPDATED = Instant.parse("2026-11-06T10:00:00Z");

    @Autowired AdminRoadmapOverviewService service;
    @Autowired MongoTemplate mongoTemplate;

    @Configuration
    static class Config {
        @Bean(destroyMethod = "close") MongoClient mongoClient() {
            String uri = System.getenv().getOrDefault("TEST_MONGO_URI",
                    "mongodb://localhost:27017/roadmap_admin_test?replicaSet=rs0&directConnection=true");
            return MongoClients.create(uri);
        }
        @Bean MongoTemplate mongoTemplate(MongoClient client) {
            return new MongoTemplate(client, "roadmap_admin_test");
        }
        @Bean AdminRoadmapOverviewService adminRoadmapOverviewService(MongoTemplate template) {
            return new AdminRoadmapOverviewService(template);
        }
    }

    @BeforeEach
    void cleanTestCollections() {
        mongoTemplate.dropCollection("RoadMap");
        mongoTemplate.dropCollection("RoadmapDraft");
        mongoTemplate.dropCollection("RoadmapPublishedCurrent");
    }

    @Test
    void filtersAndCountsServerSideWhileReturningOnlyAllowlistedMetadata() {
        mongoTemplate.getCollection("RoadMap").insertMany(List.of(
                roadmap("r-private", "teacher-1", "Private roadmap", "GROUP", 2),
                roadmap("r-public", "teacher-1", "Published roadmap", "PUBLIC", 1),
                roadmap("r-other", "teacher-2", "Other teacher", "PUBLIC", 0)));
        mongoTemplate.getCollection("RoadmapDraft").insertOne(new Document("_id", "r-private")
                .append("roadmapId", "r-private").append("updatedAt", Date.from(UPDATED))
                .append("nodes", List.of(new Document("content", "private draft text")
                        .append("resources", List.of(new Document("url", "private-draft-url"), new Document("fileId", "draft-file"))))));
        mongoTemplate.getCollection("RoadmapPublishedCurrent").insertOne(new Document("_id", "r-private")
                .append("publishedAt", Date.from(UPDATED.plusSeconds(3600)))
                .append("nodes", List.of(new Document("content", "private published text")
                        .append("resources", List.of(new Document("url", "private-published-url"))))));
        mongoTemplate.getCollection("RoadmapPublishedCurrent").insertOne(new Document("_id", "r-public")
                .append("publishedAt", Date.from(UPDATED)).append("nodes", List.of()));

        var result = service.search("teacher-1", null, (String) null, "PUBLISHED", UPDATED, null, 0, 1);

        assertThat(result.totalElements()).isEqualTo(2);
        assertThat(result.content()).hasSize(1);
        var metadata = result.content().getFirst();
        assertThat(metadata.roadmapId()).isEqualTo("r-private");
        assertThat(metadata.hasDraft()).isTrue();
        assertThat(metadata.hasPublished()).isTrue();
        assertThat(metadata.draftResourceCount()).isEqualTo(4);
        assertThat(metadata.publishedResourceCount()).isEqualTo(1);
        assertThat(metadata.updatedAt()).isEqualTo(UPDATED.plusSeconds(3600));
        assertThat(metadata.toString()).doesNotContain("private draft text", "private published text",
                "private-draft-url", "private-published-url", "draft-file");
    }

    @Test
    void draftFilterAndUpdatedWindowReturnAccurateFilteredTotal() {
        mongoTemplate.getCollection("RoadMap").insertMany(List.of(
                roadmap("r1", "teacher-1", "First", "GROUP", 0),
                roadmap("r2", "teacher-1", "Second", "PUBLIC", 0),
                roadmap("r3", "teacher-2", "Other", "PUBLIC", 0)));
        mongoTemplate.getCollection("RoadmapDraft").insertOne(new Document("_id", "r1").append("roadmapId", "r1")
                .append("updatedAt", Date.from(UPDATED)));
        mongoTemplate.getCollection("RoadmapDraft").insertOne(new Document("_id", "r2").append("roadmapId", "r2")
                .append("updatedAt", Date.from(UPDATED.plusSeconds(100))));

        var result = service.search("teacher-1", "sec", (String) null, "DRAFT", UPDATED.plusSeconds(50), null, 0, 20);

        assertThat(result.totalElements()).isEqualTo(1);
        assertThat(result.content()).extracting(row -> row.roadmapId()).containsExactly("r2");
    }

    private Document roadmap(String id, String owner, String name, String scope, int rootResources) {
        List<Document> resources = java.util.stream.IntStream.range(0, rootResources)
                .mapToObj(index -> new Document("fileId", "secret-root-file-" + index)
                        .append("url", "secret-root-url-" + index)).toList();
        return new Document("_id", id).append("ownerId", owner).append("name", name).append("scope", scope)
                .append("is_deleted", false).append("updated_date", Date.from(UPDATED))
                .append("resources", resources)
                .append("nodes", List.of(new Document("content", "private node text")
                        .append("resources", List.of(new Document("url", "secret-node-url")))));
    }
}
