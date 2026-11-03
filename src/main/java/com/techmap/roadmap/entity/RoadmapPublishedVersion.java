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
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Document(collection = "RoadmapPublishedVersion")
@CompoundIndex(name = "idx_roadmap_version_request", def = "{'requestKey': 1}", unique = true)
@CompoundIndex(name = "idx_roadmap_version_order", def = "{'roadmapId': 1, 'versionNumber': -1}")
public class RoadmapPublishedVersion {
    @Id
    String id;
    String roadmapId;
    String requestKey;
    String publishRequestId;
    String checkpointId;
    long checkpointSequence;
    long versionNumber;
    String name;
    String description;
    List<Node> nodes;
    List<Edge> edges;
    RoadmapCategoryResponse category;
    String publishedBy;
    Instant publishedAt;
}
