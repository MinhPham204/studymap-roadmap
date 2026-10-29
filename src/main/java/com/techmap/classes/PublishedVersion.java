package com.techmap.classes;

import com.techmap.learning.entity.Assignment;
import com.techmap.learning.entity.FlashcardSet;
import com.techmap.learning.entity.Quiz;
import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import java.time.Instant;
import java.util.List;

/** Insert-only publication. No update/delete API: editing a roadmap creates another snapshot. */
@Data
@Document("PublishedRoadmapVersion")
public class PublishedVersion {
    @Id private String id;
    private String roadmapId;
    private String ownerId;
    private String name;
    private String description;
    private Instant publishedAt;
    private List<Node> nodes;
    private List<Edge> edges;
    private List<Quiz> quizzes;
    private List<FlashcardSet> flashcards;
    private List<Assignment> assignments;
}
