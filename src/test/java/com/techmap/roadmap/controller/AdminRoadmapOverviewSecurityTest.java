package com.techmap.roadmap.controller;

import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.service.impl.AdminRoadmapOverviewService;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

@SpringJUnitConfig(AdminRoadmapOverviewSecurityTest.Config.class)
class AdminRoadmapOverviewSecurityTest {
    @jakarta.annotation.Resource AdminRoadmapOverviewController controller;
    @jakarta.annotation.Resource AdminRoadmapOverviewService service;

    @Test
    void teacherCannotQueryPlatformWideRoadmapMetadata() {
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken("teacher-1", "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_TEACHER"))));
        SecurityContextHolder.setContext(context);
        try {
            assertThatThrownBy(() -> controller.search(null, null, null, null, null, null, 0, 20))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(service);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Configuration
    @EnableMethodSecurity
    static class Config {
        @Bean AdminRoadmapOverviewService service() { return mock(AdminRoadmapOverviewService.class); }
        @Bean AdminRoadmapOverviewController controller(AdminRoadmapOverviewService service) {
            return new AdminRoadmapOverviewController(service);
        }
    }
}
