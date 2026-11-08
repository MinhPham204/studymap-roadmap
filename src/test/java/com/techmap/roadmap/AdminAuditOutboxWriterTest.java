package com.techmap.roadmap;

import com.techmap.roadmap.audit.AdminAuditOutboxDocument;
import com.techmap.roadmap.audit.AdminAuditOutboxRepository;
import com.techmap.roadmap.audit.AdminAuditOutboxWriter;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class AdminAuditOutboxWriterTest {
    @Test
    void writesActorAndAllowlistedCategoryStateToDurableOutbox() {
        AdminAuditOutboxRepository repository = mock(AdminAuditOutboxRepository.class);
        AdminAuditOutboxWriter writer = new AdminAuditOutboxWriter(repository);

        writer.write("roadmap.category.update.c-1.event", "admin-1", "c-1", "ROADMAP_CATEGORY_UPDATE",
                Map.of("categoryId", "c-1", "name", "Old", "description", "Before"),
                Map.of("categoryId", "c-1", "name", "New", "description", "After"));

        ArgumentCaptor<AdminAuditOutboxDocument> saved = ArgumentCaptor.forClass(AdminAuditOutboxDocument.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo("PENDING");
        assertThat(saved.getValue().getRoutingKey()).isEqualTo("admin.audit.roadmap");
        assertThat(saved.getValue().getPayload()).containsEntry("actorId", "admin-1")
                .containsEntry("correlationId", "roadmap.category.update.c-1.event")
                .containsEntry("action", "ROADMAP_CATEGORY_UPDATE");
        assertThat(saved.getValue().getPayload().get("after")).isEqualTo(Map.of(
                "categoryId", "c-1", "name", "New", "description", "After"));
    }
}
