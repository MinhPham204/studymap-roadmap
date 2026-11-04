package com.techmap.roadmap.entity;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ResourceNodeJsonTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void readsLegacyTitleAndUrlWithoutInventingMetadata() throws Exception {
        ResourceNode resource = mapper.readValue("""
                {"title":"Guide","url":"https://example.test/guide.pdf"}
                """, ResourceNode.class);

        assertThat(resource.getTitle()).isEqualTo("Guide");
        assertThat(resource.getUrl()).isEqualTo("https://example.test/guide.pdf");
        assertThat(resource.getResourceId()).isNull();
        assertThat(resource.getRequired()).isNull();
        assertThat(resource.isValidResource()).isTrue();
    }

    @Test
    void roundTripsCompleteResourceMetadata() throws Exception {
        ResourceNode source = ResourceNode.builder()
                .resourceId("resource-1")
                .fileId("file-1")
                .title("Lecture notes")
                .url("/storage/file/file-1/access")
                .kind("PDF")
                .purpose("LESSON")
                .required(true)
                .order(2)
                .build();

        ResourceNode restored = mapper.readValue(mapper.writeValueAsBytes(source), ResourceNode.class);

        assertThat(restored).usingRecursiveComparison().isEqualTo(source);
        assertThat(restored.isValidResource()).isTrue();
    }

    @Test
    void rejectsPartiallySpecifiedNewMetadata() {
        ResourceNode resource = ResourceNode.builder().resourceId("resource-1").title("Guide")
                .url("https://example.test/guide").kind("PDF").build();

        assertThat(resource.isValidResource()).isFalse();
    }

    @Test
    void rejectsUnsafeExternalUrlAndUnknownMetadataKinds() {
        ResourceNode javascript = ResourceNode.builder().resourceId("r1").title("bad")
                .url("javascript:alert(1)").kind("REFERENCE").purpose("LESSON").required(true).order(0).build();
        ResourceNode unknownKind = ResourceNode.builder().resourceId("r2").title("bad")
                .url("https://example.test").kind("SCRIPT").purpose("LESSON").required(true).order(0).build();

        assertThat(javascript.isValidResource()).isFalse();
        assertThat(unknownKind.isValidResource()).isFalse();
    }
}
