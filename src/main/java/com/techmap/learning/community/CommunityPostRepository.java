package com.techmap.learning.community;

import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface CommunityPostRepository extends MongoRepository<CommunityPost, String> {
    Optional<CommunityPost> findByIdAndDeletedFalse(String id);
    Page<CommunityPost> findByTopicIdAndDeletedFalse(String topicId, Pageable pageable);
    Page<CommunityPost> findByTopicIdAndPostTypeAndDeletedFalse(String topicId, CommunityPostType type, Pageable pageable);
}
