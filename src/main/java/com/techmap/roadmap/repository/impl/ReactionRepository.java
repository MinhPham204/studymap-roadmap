package com.techmap.roadmap.repository.impl;

import com.techmap.roadmap.entity.Reaction;
import com.techmap.roadmap.enums.EReactionContent;
import com.techmap.roadmap.repository.BaseRepository;
import org.springframework.data.mongodb.repository.Aggregation;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ReactionRepository extends BaseRepository<Reaction, String> {
  Optional<Reaction> findByUserIdAndRoadmapId(String userId, String roadmapId);

  boolean existsByUserIdAndRoadmapIdAndContentAndIsDeletedFalse(String userId, String roadmapId,
      EReactionContent content);

  Optional<Reaction> findByUserIdAndCommentId(String userId, String commentId);

  List<Reaction> findAllByRoadmapIdAndIsDeletedFalseOrderByCreatedDateAsc(String roadmapId);

  List<Reaction> findAllByCommentIdAndIsDeletedFalseOrderByCreatedDateAsc(String commentId);

  List<Reaction> findAllByCommentIdInAndIsDeletedFalse(List<String> commentIds);

  @Aggregation(pipeline = {
      "{ '$match': { 'roadmapId': { '$in': ?0 }, 'content': ?1, 'is_deleted': false } }",
      "{ '$group': { '_id': '$roadmapId', 'totalStar': { '$sum': 1 } } }",
      "{ '$project': { '_id': 0, 'roadmapId': '$_id', 'totalStar': 1 } }"
  })
  List<RoadmapReactionCountProjection> countActiveReactionsByRoadmapIdsAndContent(List<String> roadmapIds,
      String content);

  interface RoadmapReactionCountProjection {
    String getRoadmapId();

    long getTotalStar();
  }
}