package com.techmap.learning.knowledgecheck;
import com.techmap.roadmap.entity.*;
import java.time.Instant;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** Insert-only roadmap snapshot. B1 reads node content; files remain references, never fetched by AI. */
@Document("RoadmapPublishedVersion")
public record RoadmapPublishedSource(@Id String id, String roadmapId, String ownerId,
        String name, String description, List<Node> nodes, List<Edge> edges, List<RoadmapResource> resources,
        Long draftRevision, Instant publishedAt) {
    public record Summary(String versionId, Instant publishedAt, Long draftRevision) {}
    public Summary summary() { return new Summary(id, publishedAt, draftRevision); }
}
