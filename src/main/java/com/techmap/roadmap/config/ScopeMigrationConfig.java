package com.techmap.roadmap.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class ScopeMigrationConfig {

  private final MongoTemplate mongoTemplate;

  @EventListener(ApplicationReadyEvent.class)
  public void migratePrivateToGroup() {
    Query query = new Query(Criteria.where("scope").is("PRIVATE"));
    Update update = Update.update("scope", "GROUP");

    var result = mongoTemplate.updateMulti(query, update, "RoadMap");
    long modified = result.getModifiedCount();
    if (modified > 0) {
      log.info("Scope migration: updated {} roadmap(s) from PRIVATE to GROUP", modified);
    }
  }
}
