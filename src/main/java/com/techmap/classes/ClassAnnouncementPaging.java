package com.techmap.classes;

import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.springframework.data.mongodb.core.query.Criteria;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

/** Keyset cursor, bound to the requested class and audience. Every page rechecks access. */
final class ClassAnnouncementPaging {
    private ClassAnnouncementPaging() {}
    record Position(boolean pinned, Instant createdAt, String id) {}
    static String encode(String binding, ClassAnnouncement a) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString((binding + "\n" + a.isPinned() + "\n"
                + a.getCreatedAt() + "\n" + a.getId()).getBytes(StandardCharsets.UTF_8));
    }
    static Position decode(String binding, String cursor) {
        if (cursor == null) return null;
        try {
            if (cursor.length() > 2048) throw new IllegalArgumentException();
            String[] fields = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8).split("\n", -1);
            if (fields.length != 4 || !fields[0].equals(binding) || !(fields[1].equals("true") || fields[1].equals("false"))
                    || fields[3].isBlank()) throw new IllegalArgumentException();
            return new Position(Boolean.parseBoolean(fields[1]), Instant.parse(fields[2]), fields[3]);
        } catch (RuntimeException invalid) { throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID); }
    }
    static Criteria after(Position p, boolean pinned) {
        if (p == null || (p.pinned() && !pinned)) return new Criteria();
        if (!p.pinned() && pinned) return Criteria.where("_id").exists(false);
        return new Criteria().orOperator(Criteria.where("createdAt").lt(p.createdAt()),
                Criteria.where("createdAt").is(p.createdAt()).and("_id").lt(p.id()));
    }
}
