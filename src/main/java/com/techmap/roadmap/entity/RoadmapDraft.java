package com.techmap.roadmap.entity;

import com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryResponse;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Document(collection = "RoadmapDraft")
public class RoadmapDraft {
    @Id
    String id;
    String roadmapId;
    String migrationId;
    String name;
    String description;
    List<Node> nodes;
    List<Edge> edges;
    @Builder.Default
    List<RoadmapActivityAttachment> attachments = new ArrayList<>();
    RoadmapCategoryResponse category;
    String baseRoadmapVersionId;
    String basePublishEventId;
    long checkpointSequence;
    String checkpointId;
    Instant updatedAt;

    public static RoadmapDraft empty(String roadmapId) {
        return RoadmapDraft.builder()
                .id(roadmapId)
                .roadmapId(roadmapId)
                .nodes(new ArrayList<>())
                .edges(new ArrayList<>())
                .checkpointSequence(0)
                .updatedAt(Instant.now())
                .build();
    }
}
