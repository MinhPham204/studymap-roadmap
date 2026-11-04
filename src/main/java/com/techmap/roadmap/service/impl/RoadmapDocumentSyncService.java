package com.techmap.roadmap.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapCategory;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.RoadmapDraftCheckpoint;
import com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryResponse;
import com.techmap.roadmap.event.RoadmapStreamEvent;
import com.techmap.roadmap.embedding.EmbeddingSourceOutbox;
import com.techmap.roadmap.repository.impl.RoadmapCategoryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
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

  /** Persist a checkpoint into the isolated mutable Draft. Stale retries are idempotently ignored. */
  public boolean applyDraftSnapshot(RoadmapStreamEvent event) {
    if (event.getCheckpointId() == null || event.getCheckpointId().isBlank()
        || event.getCheckpointSequence() == null) {
      throw new IllegalArgumentException("Draft checkpoint identity and sequence are required");
    }
    long sequence;
    try {
      sequence = Long.parseLong(event.getCheckpointSequence());
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("Draft checkpoint sequence must be a positive integer", e);
    }
    if (sequence < 1) throw new IllegalArgumentException("Draft checkpoint sequence must be positive");

    List<Node> nodes = parseNodes(event.getNodes());
    List<Edge> edges = parseEdges(event.getEdges());
    Map<String, Object> info = parseRoadmapInfo(event.getRoadmapInfo());

    Query query = Query.query(Criteria.where("_id").is(event.getRoadmapId())
        .and("checkpointSequence").lt(sequence));
    Update update = new Update()
        .set("nodes", nodes)
        .set("edges", edges)
        .set("checkpointSequence", sequence)
        .set("checkpointId", event.getCheckpointId())
        .set("updatedAt", java.time.Instant.now());
    if (info != null) {
      if (info.containsKey("name")) update.set("name", info.get("name"));
      if (info.containsKey("description")) update.set("description", info.get("description"));
      Object categoryValue = info.get("category");
      if (categoryValue instanceof Map<?, ?> category) {
        update.set("category", toCategoryResponse(category));
      }
    }

    RoadmapDraft updated = mongoTemplate.findAndModify(query, update,
        FindAndModifyOptions.options().returnNew(true), RoadmapDraft.class);
    if (updated != null) {
      stagePublishCheckpoint(event, sequence, nodes, edges, info);
      log.info("Persisted Draft checkpoint {} ({}) for roadmap {}", event.getCheckpointId(), sequence,
          event.getRoadmapId());
      return true;
    }

    RoadmapDraft current = mongoTemplate.findById(event.getRoadmapId(), RoadmapDraft.class);
    if (current == null) {
      throw new IllegalStateException("Draft must be initialized before checkpoint persistence");
    }
    if (current.getCheckpointSequence() >= sequence) {
      stagePublishCheckpoint(event, sequence, nodes, edges, info);
      log.info("Ignored stale/duplicate Draft checkpoint {} ({}) for roadmap {}", event.getCheckpointId(),
          sequence, event.getRoadmapId());
      return true;
    }
    throw new IllegalStateException("Draft checkpoint could not be applied");
  }

  private void stagePublishCheckpoint(RoadmapStreamEvent event, long sequence, List<Node> nodes,
      List<Edge> edges, Map<String, Object> info) {
    String requestId = event.getPublishRequestId();
    if (requestId == null || requestId.isBlank()) return;
    String requestKey = event.getRoadmapId() + ":" + requestId;
    if (mongoTemplate.exists(Query.query(Criteria.where("_id").is(requestKey)), RoadmapDraftCheckpoint.class)) return;

    Object category = info == null ? null : info.get("category");
    RoadmapDraftCheckpoint checkpoint = RoadmapDraftCheckpoint.builder()
        .id(requestKey)
        .roadmapId(event.getRoadmapId())
        .publishRequestId(requestId)
        .checkpointId(event.getCheckpointId())
        .checkpointSequence(sequence)
        .stateVector(event.getStateVector())
        .basePublishEventId(java.util.Optional.ofNullable(mongoTemplate.findById(event.getRoadmapId(), RoadmapDraft.class))
            .map(RoadmapDraft::getBasePublishEventId).orElse(null))
        .name(info == null ? null : (String) info.get("name"))
        .description(info == null ? null : (String) info.get("description"))
        .nodes(nodes)
        .edges(edges)
        .attachments(java.util.Optional.ofNullable(mongoTemplate.findById(event.getRoadmapId(), RoadmapDraft.class))
            .map(RoadmapDraft::getAttachments).orElse(List.of()))
        .category(category instanceof Map<?, ?> map ? toCategoryResponse(map) : null)
        .createdAt(java.time.Instant.now())
        .build();
    try {
      mongoTemplate.insert(checkpoint);
    } catch (DuplicateKeyException duplicateDelivery) {
      // The first checkpoint staged for a publishRequestId is the one that Publish uses.
    }
  }

  private RoadmapCategoryResponse toCategoryResponse(Map<?, ?> category) {
    Object id = category.get("id");
    Object name = category.get("name");
    Object description = category.get("description");
    return RoadmapCategoryResponse.builder()
        .id(id == null ? null : id.toString())
        .name(name == null ? null : name.toString())
        .description(description == null ? null : description.toString())
        .build();
  }

  private List<Node> parseNodes(String nodesJson) {
    if (nodesJson == null || nodesJson.isBlank()) {
      return List.of();
    }
    try {
      List<Node> nodes = objectMapper.readValue(nodesJson, new TypeReference<>() {
      });
      nodes.stream().filter(node -> node.getResources() != null)
          .flatMap(node -> node.getResources().stream())
          .filter(resource -> !resource.isValidResource())
          .findFirst()
          .ifPresent(resource -> {
            throw new IllegalArgumentException("Invalid roadmap node resource metadata");
          });
      return nodes;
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
