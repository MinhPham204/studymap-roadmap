package com.techmap.roadmap.repository.impl;

import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ECreationSource;
import com.techmap.roadmap.repository.BaseRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RoadMapRepository extends BaseRepository<RoadMap, String>, RoadMapRevisionWriter<RoadMap> {
        Optional<RoadMap> findByIdAndIsDeletedFalse(String userId);

        long countByOwnerIdAndIsDeletedFalse(String ownerId);

        long countByOwnerIdAndCreationPeriodId(String ownerId, String creationPeriodId);

        Page<RoadMap> findAllByOwnerIdAndIsDeletedFalse(String ownerId, Pageable pageable);

        @Query(value = "{ 'ownerId': ?0, 'is_deleted': false, 'name': { $regex: ?1, $options: 'i' } }")
        Page<RoadMap> findAllByOwnerIdAndIsDeletedFalseAndNameRegex(String ownerId, String regex, Pageable pageable);

        @Query(value = "{ 'ownerId': ?0, '_id': ?1, 'is_deleted': false }")
        Optional<RoadMap> findByOwnerIdAndIdAndIsDeletedFalse(String ownerId, String userId);

        @Query(value = "{ 'permissions': { $elemMatch: { 'userId': ?0, 'permission': { $in: ['VIEW','EDIT'] } } }, 'is_deleted': false }")
        Page<RoadMap> findSharedRoadmaps(String userId, Pageable pageable);

        @Query(value = "{ 'permissions': { $elemMatch: { 'userId': ?0, 'permission': { $in: ['VIEW','EDIT'] } } }, 'name': { $regex: ?1, $options: 'i' }, 'is_deleted': false }")
        Page<RoadMap> findSharedRoadmapsByName(String userId, String regex, Pageable pageable);

        Page<RoadMap> findAllByScopeAndIsDeletedFalse(EAccessStatusRoadmap scope, Pageable pageable);

        @Query(value = "{ 'scope': ?0, 'name': { $regex: ?1, $options: 'i' }, 'is_deleted': false }")
        Page<RoadMap> findAllByScopeAndIsDeletedFalseAndNameRegex(EAccessStatusRoadmap scope, String regex,
                        Pageable pageable);

        Optional<RoadMap> findByIdAndScopeAndIsDeletedFalse(String id, EAccessStatusRoadmap scope);

        @Query(value = "{ 'permissions': { $elemMatch: { 'userId': ?0 } }, 'is_deleted': false }")
        List<RoadMap> findByPermissions_UserIdAndIsDeletedFalse(String userId);

        @Query(value = "{ 'nodes.nodeId': { $in: ?0 }, 'is_deleted': false }")
        List<RoadMap> findByNodes_NodeIdInAndIsDeletedFalse(List<String> nodeIds);

        @Query(value = "{ 'nodes.nodeId': ?0, 'is_deleted': false }", exists = true)
        boolean existsByNodes_NodeIdAndIsDeletedFalse(String nodeId);

        Page<RoadMap> findAllByOwnerIdAndIsDeletedFalseAndCreationSource(String ownerId, ECreationSource creationSource,
                        Pageable pageable);

        @Query(value = "{ 'ownerId': ?0, 'is_deleted': false, 'creationSource': ?1, 'name': { $regex: ?2, $options: 'i' } }")
        Page<RoadMap> findAllByOwnerIdAndIsDeletedFalseAndCreationSourceAndNameRegex(String ownerId,
                        ECreationSource creationSource, String regex, Pageable pageable);
}
