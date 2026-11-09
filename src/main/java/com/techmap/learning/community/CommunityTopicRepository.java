package com.techmap.learning.community;

import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface CommunityTopicRepository extends MongoRepository<CommunityTopic, String> {
    Optional<CommunityTopic> findByIdAndDeletedFalse(String id);
    java.util.List<CommunityTopic> findByDeletedFalseOrderByNameAsc();
}
