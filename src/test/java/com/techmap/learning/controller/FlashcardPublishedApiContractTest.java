package com.techmap.learning.controller;

import com.techmap.roadmap.config.aop.annotation.CheckRoadmapAccess;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import static org.assertj.core.api.Assertions.assertThat;

class FlashcardPublishedApiContractTest {

  @Test
  void publishedFlashcardEndpointsKeepRoleAndRoadmapAccessGuards() throws NoSuchMethodException {
    var teacherGuard = FlashcardTeacherController.class
        .getMethod("getPublishedForRoadmap", String.class, String.class)
        .getAnnotation(CheckRoadmapAccess.class);
    var studentListGuard = FlashcardStudentController.class
        .getMethod("publishedSetsForRoadmap", String.class)
        .getAnnotation(CheckRoadmapAccess.class);
    var studentSessionGuard = FlashcardStudentController.class
        .getMethod("startPublished", String.class, String.class)
        .getAnnotation(CheckRoadmapAccess.class);

    assertThat(FlashcardTeacherController.class.getAnnotation(PreAuthorize.class).value()).contains("TEACHER");
    assertThat(FlashcardStudentController.class.getAnnotation(PreAuthorize.class).value()).contains("STUDENT");
    assertThat(teacherGuard.roadmapIdParam()).isEqualTo("roadmapId");
    assertThat(studentListGuard.roadmapIdParam()).isEqualTo("roadmapId");
    assertThat(studentSessionGuard.roadmapIdParam()).isEqualTo("roadmapId");
  }
}
