package com.techmap.learning.community;

import java.util.Collection;
import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface CommunityReactionRepository extends MongoRepository<CommunityReaction, String> {
    boolean existsByTargetTypeAndTargetIdAndUserId(CommunityTargetType type, String targetId, String userId);
    long deleteByTargetTypeAndTargetIdAndUserId(CommunityTargetType type, String targetId, String userId);
    List<CommunityReaction> findByTargetTypeAndUserIdAndTargetIdIn(CommunityTargetType type, String userId, Collection<String> targetIds);
}
