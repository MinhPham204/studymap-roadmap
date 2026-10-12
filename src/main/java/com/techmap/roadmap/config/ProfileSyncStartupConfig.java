package com.techmap.roadmap.config;

import com.techmap.roadmap.service.impl.ProfileSyncService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;

/**
 * Configuration to sync user roles from Profile Service on application startup.
 * This ensures that RoadMapAccessPermission.role is populated for existing data
 * where the role field was added later and is currently null.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class ProfileSyncStartupConfig {

  private final ProfileSyncService profileSyncService;

  /**
   * Sync roles for all RoadMapAccessPermission entries on application startup.
   * Runs asynchronously to not block application startup.
   * 
   * Only syncs permissions where role is null (not yet populated).
   */
  @Async
  @EventListener(ApplicationReadyEvent.class)
  public void syncRolesOnStartup() {
    log.info("Starting role sync on application startup...");

    try {
      int updatedCount = profileSyncService.syncRolesForAllRoadmaps();

      if (updatedCount > 0) {
        log.info("Role sync completed: {} permissions updated", updatedCount);
      } else {
        log.info("Role sync completed: no permissions needed updating");
      }

    } catch (Exception e) {
      log.error("Role sync on startup failed: {}", e.getMessage(), e);
      // Don't throw - startup should continue even if sync fails
    }
  }
}
