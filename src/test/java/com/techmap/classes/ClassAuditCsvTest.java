package com.techmap.classes;
import org.junit.jupiter.api.Test;
import java.io.StringWriter;
import java.time.Instant;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
class ClassAuditCsvTest {
    @Test void quotesUnicodeAndNeutralizesFormulasIncludingLeadingControls() throws Exception {
        for (String value : List.of("=SUM(1)", "+cmd", "-cmd", "@cmd", "\t=cmd", "\u0000=cmd", "\u00a0@cmd", "\ufeff=cmd"))
            assertThat(ClassAuditService.cell(value)).startsWith("\"'");
        assertThat(ClassAuditService.cell("Tiếng Việt, \"hello\"\nline")).isEqualTo("\"Tiếng Việt, \"\"hello\"\"\nline\"");
        var out = new StringWriter();
        var now = Instant.now();
        ClassAuditService.writeCsv(new ClassAuditService.Export(now, List.of(new ClassAuditEvent("e", "c", "Nguyễn", "A", "t", now, 1, List.of("name")))), out);
        assertThat(out.toString()).contains("Nguyễn", "coverageFrom");
        var empty = new StringWriter(); ClassAuditService.writeCsv(new ClassAuditService.Export(null, List.of()), empty);
        assertThat(empty.toString().split("\r\n")).hasSize(1);
    }
}
