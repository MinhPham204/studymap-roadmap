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
import java.util.List;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Document(collection = "RoadmapDraftCheckpoint")
public class RoadmapDraftCheckpoint {
    @Id
    String id;
    String roadmapId;
    String publishRequestId;
    String checkpointId;
    long checkpointSequence;
    String stateVector;
    String basePublishEventId;
    String name;
    String description;
    List<Node> nodes;
    List<Edge> edges;
    List<RoadmapActivityAttachment> attachments;
    RoadmapCategoryResponse category;
    Instant createdAt;
}
