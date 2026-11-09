package com.techmap.learning.community;

import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface CommunityReplyRepository extends MongoRepository<CommunityReply, String> {
    Optional<CommunityReply> findByIdAndDeletedFalse(String id);
    Page<CommunityReply> findByPostIdAndDeletedFalse(String postId, Pageable pageable);
}
