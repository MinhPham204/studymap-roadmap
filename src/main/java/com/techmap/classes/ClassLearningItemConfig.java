package com.techmap.classes;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** Explicit allocation-specific configuration; absent fields inherit their defaults. */
@Document("ClassLearningItemConfig")
public record ClassLearningItemConfig(@Id String id, String allocationId, String type, String nodeId,
        String itemId, Instant deadlineAt, Boolean required) {}
