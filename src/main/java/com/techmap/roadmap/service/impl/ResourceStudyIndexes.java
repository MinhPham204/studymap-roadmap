package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.entity.ResourceStudyEvent;
import com.techmap.roadmap.entity.ResourceStudySession;
import com.techmap.roadmap.entity.ResourceStudyState;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.stereotype.Component;

/** Explicit indexes because Mongo auto-index creation is not enabled in this service. */
@Component
@RequiredArgsConstructor
public class ResourceStudyIndexes {
    private final MongoTemplate mongo;

    @EventListener(ApplicationReadyEvent.class)
    public void ensure() {
        mongo.indexOps(ResourceStudyState.class).ensureIndex(new Index()
                .on("userId", Sort.Direction.ASC).on("allocationId", Sort.Direction.ASC)
                .on("roadmapId", Sort.Direction.ASC).on("nodeId", Sort.Direction.ASC)
                .on("resourceId", Sort.Direction.ASC).on("contentRevision", Sort.Direction.ASC)
                .unique().named("resource_study_scope"));
        mongo.indexOps(ResourceStudySession.class).ensureIndex(new Index()
                .on("userId", Sort.Direction.ASC).on("openEventId", Sort.Direction.ASC)
                .unique().named("resource_session_open_event"));
        mongo.indexOps(ResourceStudySession.class).ensureIndex(new Index()
                .on("stateId", Sort.Direction.ASC).on("openedAt", Sort.Direction.DESC)
                .named("resource_session_state"));
        mongo.indexOps(ResourceStudyEvent.class).ensureIndex(new Index()
                .on("stateId", Sort.Direction.ASC).on("receivedAt", Sort.Direction.ASC)
                .named("resource_event_state"));
    }
}
