package com.techmap.roadmap.dto.response.roadmap;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

/** Self-study progress of the caller on one roadmap: DONE nodes out of the nodes of the preview source. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadmapProgressResponse {
    int done;
    int total;
}
