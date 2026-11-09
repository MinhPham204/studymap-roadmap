package com.techmap.learning.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.service.SubmissionHtmlSanitizer;
import java.util.List;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.test.util.ReflectionTestUtils;

class AssignmentSubmissionHtmlBackfillTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final SubmissionHtmlSanitizer sanitizer = new SubmissionHtmlSanitizer();
    private final AssignmentSubmissionHtmlBackfill backfill = new AssignmentSubmissionHtmlBackfill(mongo, sanitizer);

    private static AssignmentSubmission row(String id, String text) {
        AssignmentSubmission s = AssignmentSubmission.builder().assignmentId("a").studentId("s-" + id).textContent(text).build();
        s.setId(id);
        return s;
    }

    @SafeVarargs
    private void pages(List<AssignmentSubmission>... pages) {
        var first = pages[0];
        var rest = java.util.Arrays.copyOfRange(pages, 1, pages.length);
        var stub = when(mongo.find(any(Query.class), eq(AssignmentSubmission.class))).thenReturn(first);
        for (var p : rest) stub = stub.thenReturn(p);
        stub.thenReturn(List.of());
    }

    @Test void dryRunReportsWhatWouldChangeAndWritesNothing() {
        pages(List.of(row("1", "<p>ok</p>"), row("2", "<p>x</p><script>steal()</script>"), row("3", "<img src=x onerror=a()>"),
                row("4", "plain text"), row("5", "<p onclick=\"x()\">hi</p>")));

        var report = backfill.run(false, 100);

        assertThat(report.write()).isFalse();
        assertThat(report.scanned()).isEqualTo(5);
        assertThat(report.changed()).isEqualTo(3);
        assertThat(report.changedIds()).containsExactly("2", "3", "5");
        assertThat(report.emptied()).isEqualTo(1); // row 3 had only an active element
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(AssignmentSubmission.class));
        verify(mongo, never()).save(any());
        verify(mongo, never()).remove(any(Query.class), eq(AssignmentSubmission.class));
    }

    @Test void writeModeUpdatesOnlyTheChangedRowsAndOnlyTheTextField() {
        pages(List.of(row("1", "<p>ok</p>"), row("2", "<p>x</p><script>steal()</script>")));

        var report = backfill.run(true, 100);

        assertThat(report.changed()).isEqualTo(1);
        var query = ArgumentCaptor.forClass(Query.class);
        var update = ArgumentCaptor.forClass(Update.class);
        verify(mongo, times(1)).updateFirst(query.capture(), update.capture(), eq(AssignmentSubmission.class));
        assertThat(query.getValue().getQueryObject()).isEqualTo(new Document("id", "2"));
        assertThat(update.getValue().getUpdateObject()).isEqualTo(new Document("$set", new Document("textContent", "<p>x</p>")));
        verify(mongo, never()).remove(any(Query.class), eq(AssignmentSubmission.class));
    }

    @Test void pagesByIdAndStopsOnAShortPage() {
        pages(List.of(row("1", "a"), row("2", "b")), List.of(row("3", "<script>x()</script>c")));

        var report = backfill.run(false, 2);

        assertThat(report.scanned()).isEqualTo(3);
        var queries = ArgumentCaptor.forClass(Query.class);
        verify(mongo, times(2)).find(queries.capture(), eq(AssignmentSubmission.class));
        assertThat(queries.getAllValues().get(0).getQueryObject().get("id")).isNull();
        assertThat((Document) queries.getAllValues().get(1).getQueryObject().get("id")).containsEntry("$gt", "2");
        assertThat(queries.getAllValues().get(1).getLimit()).isEqualTo(2);
        // Property name; MongoTemplate maps `id` to `_id` (confirmed against a real MongoDB in the integration test).
        assertThat(queries.getAllValues().get(1).getSortObject()).isEqualTo(new Document("id", 1));
    }

    @Test void aSecondRunOverAlreadyCleanedRowsReportsZero() {
        String once = sanitizer.sanitize("<p>x</p><script>steal()</script><a href=\"javascript:1\">l</a>");
        pages(List.of(row("1", once), row("2", sanitizer.sanitize("Tiếng Việt & ký tự <b>đậm</b>"))));

        var report = backfill.run(true, 100);

        assertThat(report.changed()).isZero();
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(AssignmentSubmission.class));
    }

    @Test void aFailedUpdateIsCountedAndTheRunnerFailsLoudly() {
        pages(List.of(row("1", "<script>a()</script>x"), row("2", "<script>b()</script>y")));
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(AssignmentSubmission.class)))
                .thenThrow(new IllegalStateException("private detail")).thenReturn(null);

        var report = backfill.run(true, 100);
        assertThat(report.failed()).isEqualTo(1);
        assertThat(report.changed()).isEqualTo(2);

        pages(List.of(row("1", "<script>a()</script>x")));
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(AssignmentSubmission.class))).thenThrow(new IllegalStateException("x"));
        var runner = new AssignmentSubmissionHtmlBackfillRunner(backfill);
        ReflectionTestUtils.setField(runner, "write", true);
        ReflectionTestUtils.setField(runner, "batchSize", 10);
        assertThatThrownBy(() -> runner.run(mock(ApplicationArguments.class))).isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("script");
    }

    @Test void runnerDefaultsToDryRun() {
        pages(List.of(row("1", "<script>a()</script>x")));
        var runner = new AssignmentSubmissionHtmlBackfillRunner(backfill);
        ReflectionTestUtils.setField(runner, "batchSize", 10); // `write` keeps its Java default (false), like the property default
        assertThatCode(() -> runner.run(mock(ApplicationArguments.class))).doesNotThrowAnyException();
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(AssignmentSubmission.class));
    }

    @Test void rowsWithoutTextAreSkipped() {
        pages(List.of(row("1", null), row("2", "<script>a()</script>x")));
        var report = backfill.run(false, 100);
        assertThat(report.scanned()).isEqualTo(2);
        assertThat(report.changed()).isEqualTo(1);
    }

    @Test void notEnabledMeansNoBeansAndNoDatabaseAccess() {
        var runner = new ApplicationContextRunner()
                .withBean(MongoTemplate.class, () -> mongo)
                .withBean(SubmissionHtmlSanitizer.class)
                .withUserConfiguration(AssignmentSubmissionHtmlBackfill.class, AssignmentSubmissionHtmlBackfillRunner.class);
        // Default (property absent) and explicitly false: neither bean exists, so nothing can run at startup.
        runner.run(context -> assertThat(context).doesNotHaveBean(AssignmentSubmissionHtmlBackfill.class)
                .doesNotHaveBean(AssignmentSubmissionHtmlBackfillRunner.class));
        runner.withPropertyValues("app.learning.submission-html-backfill=false").run(context ->
                assertThat(context).doesNotHaveBean(AssignmentSubmissionHtmlBackfill.class).doesNotHaveBean(AssignmentSubmissionHtmlBackfillRunner.class));
        // Only the explicit switch creates them; the write switch is a separate property that defaults to off.
        runner.withPropertyValues("app.learning.submission-html-backfill=true").run(context ->
                assertThat(context).hasSingleBean(AssignmentSubmissionHtmlBackfill.class).hasSingleBean(AssignmentSubmissionHtmlBackfillRunner.class));
        // Spring only calls its own aware callbacks (setApplicationContext…) on the mock; no read or write is ever issued.
        assertThat(org.mockito.Mockito.mockingDetails(mongo).getInvocations())
                .allSatisfy(call -> assertThat(call.getMethod().getName()).startsWith("set"));
    }
}
