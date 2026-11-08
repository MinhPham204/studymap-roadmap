package com.techmap.learning.mylearning;

import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface MyLearningItemRepository extends MongoRepository<MyLearningItem,String> {
    Optional<MyLearningItem> findByIdAndUserId(String id,String userId);
}
