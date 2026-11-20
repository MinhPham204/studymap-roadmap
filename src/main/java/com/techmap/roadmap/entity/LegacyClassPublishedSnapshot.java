package com.techmap.roadmap.entity;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

/** Read-only compatibility with the original class Published snapshot collection. */
@Data
@Document("PublishedRoadmapVersion")
public class LegacyClassPublishedSnapshot {
    @Id private String id;
    private String roadmapId;
    private String ownerId;
    private String name;
    private String description;
    private Instant publishedAt;
    private List<Node> nodes;
    private List<Edge> edges;
    private List<com.techmap.learning.entity.FlashcardSet> flashcards;
}
