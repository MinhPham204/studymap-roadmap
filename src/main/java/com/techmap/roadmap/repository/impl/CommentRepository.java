package com.techmap.roadmap.repository.impl;

import com.techmap.roadmap.entity.Comment;
import com.techmap.roadmap.repository.BaseRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CommentRepository extends BaseRepository<Comment, String> {
  Optional<Comment> findByIdAndIsDeletedFalse(String id);

  List<Comment> findAllByRoadmapIdAndNodeIdIsNullAndIsDeletedFalseOrderByCreatedDateAsc(String roadmapId);

  List<Comment> findAllByRoadmapIdAndNodeIdAndIsDeletedFalseOrderByCreatedDateAsc(String roadmapId, String nodeId);

  Page<Comment> findAllByRoadmapIdAndNodeIdIsNullAndReplyToIsNullAndIsDeletedFalse(String roadmapId, Pageable pageable);

  Page<Comment> findAllByRoadmapIdAndNodeIdAndReplyToIsNullAndIsDeletedFalse(String roadmapId, String nodeId,
      Pageable pageable);

  List<Comment> findAllByRoadmapIdAndNodeIdIsNullAndReplyToInAndIsDeletedFalseOrderByCreatedDateAsc(String roadmapId,
      List<String> replyTo);

  List<Comment> findAllByRoadmapIdAndNodeIdAndReplyToInAndIsDeletedFalseOrderByCreatedDateAsc(String roadmapId,
      String nodeId, List<String> replyTo);
}