package com.techmap.roadmap.dto.response.roadmap;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.Instant;

/**
 * One way the caller reaches a roadmap of the shared list: a class assignment or a direct share.
 * Progress and schedule belong to this source only and are never combined with another source.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadmapSourceResponse {
    public enum Kind { CLASS, DIRECT }

    Kind kind;
    /** Class context; all null for a direct share. */
    String classId;
    String className;
    /** Set only when the assignment targets a group of the class. */
    String groupId;
    String groupName;
    String allocationId;
    Boolean publishedAvailable;
    RoadmapProgressResponse progress;
    /** Schedule of the whole assignment; node and activity deadlines are not included. */
    Instant startAt;
    Instant deadlineAt;
}
