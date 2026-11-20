package com.techmap.classes;

import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.io.Writer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ClassAuditService {
    private final MongoTemplate mongo;
    private final ClassService classes;
    private static final int MAX_ROWS = 10000;
    public record Export(Instant coverageFrom, List<ClassAuditEvent> events) {}

    public Export export(String classId, String userId, Instant from, Instant to) {
        if (!classes.roster(classId, userId).owner()) throw new AppException(ErrorCode.FORBIDDEN);
        Instant end = to == null ? Instant.now() : to;
        Instant start = from == null ? end.minus(Duration.ofDays(30)) : from;
        if (!start.isBefore(end) || Duration.between(start, end).compareTo(Duration.ofDays(90)) > 0)
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        var events = new ArrayList<ClassAuditEvent>();
        events.addAll(read(classId, start, end, "Classroom", MAX_ROWS + 1));
        events.addAll(read(classId, start, end, "ClassAnnouncement", MAX_ROWS + 1));
        if (events.size() > MAX_ROWS) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        events.sort(Comparator.comparing(ClassAuditEvent::occurredAt).thenComparing(ClassAuditEvent::eventId));
        var first = new ArrayList<ClassAuditEvent>();
        first.addAll(read(classId, null, null, "Classroom", 1));
        first.addAll(read(classId, null, null, "ClassAnnouncement", 1));
        Instant coverage = first.stream().map(ClassAuditEvent::occurredAt).min(Comparator.naturalOrder()).orElse(null);
        return new Export(coverage, List.copyOf(events));
    }

    private List<ClassAuditEvent> read(String classId, Instant from, Instant to, String collection, int limit) {
        var stages = new ArrayList<org.springframework.data.mongodb.core.aggregation.AggregationOperation>();
        stages.add(Aggregation.match(Criteria.where(collection.equals("Classroom") ? "_id" : "classId").is(classId)));
        stages.add(Aggregation.unwind("auditEvents"));
        if (from != null) stages.add(Aggregation.match(Criteria.where("auditEvents.occurredAt").gte(from).lt(to)));
        stages.add(Aggregation.replaceRoot("auditEvents"));
        stages.add(Aggregation.sort(Sort.by("occurredAt", "eventId")));
        stages.add(Aggregation.limit(limit));
        return mongo.aggregate(Aggregation.newAggregation(stages), collection, ClassAuditEvent.class).getMappedResults();
    }

    public static void writeCsv(Export export, Writer writer) throws IOException {
        writer.write('\ufeff');
        writer.write("eventId,classId,actorId,action,targetId,occurredAt,revision,changedFields,coverageFrom\r\n");
        for (var event : export.events()) {
            String[] values = { event.eventId(), event.classId(), event.actorId(), event.action(), event.targetId(),
                    event.occurredAt().toString(), Long.toString(event.revision()), String.join(";", event.changedFields()),
                    export.coverageFrom() == null ? "" : export.coverageFrom().toString() };
            for (int i = 0; i < values.length; i++) { if (i > 0) writer.write(','); writer.write(cell(values[i])); }
            writer.write("\r\n");
        }
        writer.flush();
    }
    static String cell(String value) {
        String text = value == null ? "" : value;
        int start = 0;
        while (start < text.length() && (Character.isWhitespace(text.charAt(start)) || Character.isSpaceChar(text.charAt(start))
                || Character.isISOControl(text.charAt(start)) || text.charAt(start) == '\ufeff')) start++;
        if (start < text.length() && "=+-@".indexOf(text.charAt(start)) >= 0) text = "'" + text;
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }
}
