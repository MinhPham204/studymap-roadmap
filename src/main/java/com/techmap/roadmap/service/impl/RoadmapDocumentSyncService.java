package com.techmap.roadmap.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapCategory;
import com.techmap.roadmap.event.RoadmapStreamEvent;
import com.techmap.roadmap.embedding.EmbeddingSourceOutbox;
import com.techmap.roadmap.repository.impl.RoadmapCategoryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * Persists real-time document snapshots from Hocuspocus (via Redis Stream) to
 * MongoDB.
 * Uses targeted $set updates to overwrite only the collaborative-editing fields
 * (nodes, edges, name, description, category) while preserving all other fields
 * (permissions, ownerId, scope, imageUrl, isDeleted, timestamps).
 */
@Service
@Slf4j
public class RoadmapDocumentSyncService {

  private final MongoTemplate mongoTemplate;
  private final ObjectMapper objectMapper;
  private final RoadmapCategoryRepository roadmapCategoryRepository;
  private final EmbeddingSourceOutbox outbox;

  public RoadmapDocumentSyncService(MongoTemplate mongoTemplate, ObjectMapper objectMapper,
      RoadmapCategoryRepository roadmapCategoryRepository) {
    this(mongoTemplate, objectMapper, roadmapCategoryRepository, null);
  }

  @Autowired
  public RoadmapDocumentSyncService(MongoTemplate mongoTemplate, ObjectMapper objectMapper,
      RoadmapCategoryRepository roadmapCategoryRepository, EmbeddingSourceOutbox outbox) {
    this.mongoTemplate = mongoTemplate;
    this.objectMapper = objectMapper;
    this.roadmapCategoryRepository = roadmapCategoryRepository;
    this.outbox = outbox;
  }

  private static final String COLLECTION = "RoadMap";

  /**
   * Apply a full document snapshot to MongoDB.
   *
   * @param event the stream event containing nodes, edges, and roadmapInfo JSON
   * @return true if the document was found and updated, false if roadmap not
   *         found
   * @throws RuntimeException if JSON parsing or MongoDB write fails
   */
  public boolean applySnapshot(RoadmapStreamEvent event) {
    String roadmapId = event.getRoadmapId();

    // Check if roadmap exists (and is not soft-deleted)
    Query findQuery = Query.query(
        Criteria.where("_id").is(roadmapId)
            .and("is_deleted").ne(true));

    // Use RoadMap.class (not collection name string) so Spring Data
    // auto-converts the String _id to ObjectId via @MongoId mapping.
    boolean exists = mongoTemplate.exists(findQuery, RoadMap.class);
    if (!exists) {
      log.warn("Roadmap {} not found or is deleted — skipping sync", roadmapId);
      return false;
    }

    // Compare Redis numeric ids, never client timestamps. Re-delivery cannot overwrite a newer snapshot.
    if (event.getStreamId() == null || !event.getStreamId().matches("[0-9]+-[0-9]+")) {
      throw new IllegalArgumentException("Missing trusted Redis stream id");
    }
    String[] parts = event.getStreamId().split("-");
    long millis = Long.parseLong(parts[0]), sequence = Long.parseLong(parts[1]);
    findQuery.addCriteria(new Criteria().orOperator(
        Criteria.where("realtimeMillis").is(null),
        Criteria.where("realtimeMillis").lt(millis),
        Criteria.where("realtimeMillis").is(millis).and("realtimeSequence").lt(sequence)));

    // Parse JSON fields
    List<Node> nodes = parseNodes(event.getNodes());
    List<Edge> edges = parseEdges(event.getEdges());
    Map<String, Object> roadmapInfo = parseRoadmapInfo(event.getRoadmapInfo());

    // Build targeted $set update
    Update update = new Update();
    update.inc("sourceRevision", 1L);
    update.set("realtimeMillis", millis).set("realtimeSequence", sequence);
    update.set("nodes", nodes);
    update.set("edges", edges);

    // Update name and description from roadmapInfo if present
    if (roadmapInfo != null) {
      if (roadmapInfo.containsKey("name")) {
        update.set("name", roadmapInfo.get("name"));
      }
      if (roadmapInfo.containsKey("description")) {
        update.set("description", roadmapInfo.get("description"));
      }

      // Resolve category @DBRef if category info is provided
      Object categoryObj = roadmapInfo.get("category");
      if (categoryObj instanceof Map) {
        @SuppressWarnings("unchecked")
        Map<String, Object> categoryMap = (Map<String, Object>) categoryObj;
        String categoryId = (String) categoryMap.get("id");
        if (categoryId != null) {
          RoadmapCategory category = roadmapCategoryRepository.findByIdAndIsDeletedFalse(categoryId)
              .orElse(null);
          if (category != null) {
            update.set("category", category);
          } else {
            log.warn("Category {} not found for roadmap {} — skipping category update",
                categoryId, roadmapId);
          }
        }
      }
    }

    if (outbox != null && outbox.isEnabled()) {
      var saved = outbox.writeIfPresent(() -> mongoTemplate.findAndModify(findQuery, update,
          FindAndModifyOptions.options().returnNew(true), RoadMap.class));
      if (saved == null) {
        log.warn("Roadmap {} was not matched for update (stale or deleted)", roadmapId);
      }
      return true;
    }
    var result = mongoTemplate.updateFirst(findQuery, update, RoadMap.class);

    if (result.getMatchedCount() == 0) {
      log.warn("Roadmap {} was not matched for update (may have been deleted concurrently)", roadmapId);
      return true; // stale/duplicate or concurrent deletion: safe to ACK, no content written
    }

    log.info("Synced roadmap {} — {} nodes, {} edges",
        roadmapId, nodes.size(), edges.size());
    return true;
  }

  private List<Node> parseNodes(String nodesJson) {
    if (nodesJson == null || nodesJson.isBlank()) {
      return List.of();
    }
    try {
      return objectMapper.readValue(nodesJson, new TypeReference<>() {
      });
    } catch (Exception e) {
      throw new RuntimeException("Failed to parse nodes JSON: " + e.getMessage(), e);
    }
  }

  private List<Edge> parseEdges(String edgesJson) {
    if (edgesJson == null || edgesJson.isBlank()) {
      return List.of();
    }
    try {
      return objectMapper.readValue(edgesJson, new TypeReference<>() {
      });
    } catch (Exception e) {
      throw new RuntimeException("Failed to parse edges JSON: " + e.getMessage(), e);
    }
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> parseRoadmapInfo(String roadmapInfoJson) {
    if (roadmapInfoJson == null || roadmapInfoJson.isBlank()) {
      return null;
    }
    try {
      return objectMapper.readValue(roadmapInfoJson, Map.class);
    } catch (Exception e) {
      throw new RuntimeException("Failed to parse roadmapInfo JSON: " + e.getMessage(), e);
    }
  }
}
