package com.techmap.learning.entity;

import lombok.*;
import lombok.experimental.FieldDefaults;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
@Document(collection = "Quiz")
@CompoundIndexes({
        @CompoundIndex(name = "idx_quiz_teacher", def = "{'teacher_id': 1, 'deleted': 1, 'created_at': -1}"),
        @CompoundIndex(name = "idx_quiz_roadmap", def = "{'roadmap_id': 1, 'visible': 1, 'deleted': 1}"),
        @CompoundIndex(name = "idx_quiz_node", def = "{'node_id': 1, 'visible': 1, 'deleted': 1}")
})
public class Quiz extends BaseModel {
    @Field("knowledge_check_publication_id")
    String knowledgeCheckPublicationId;
    @Field("knowledge_check_required")
    Boolean knowledgeCheckRequired;

    @Field("title")
    String title;

    @Field("description")
    String description;

    @Field("teacher_id")
    String teacherId;

    @Field("roadmap_id")
    String roadmapId;

    @Field("node_id")
    String nodeId;

    @Field("visible")
    @Builder.Default
    Boolean visible = true;

    @Field("library_listed")
    Boolean libraryListed;

    @Field("start_date")
    LocalDateTime startDate;

    @Field("end_date")
    LocalDateTime endDate;

    @Field("duration_minutes")
    Integer durationMinutes;

    @Field("passing_score")
    @Builder.Default
    Integer passingScore = 80;

    @Field("max_attempts")
    Integer maxAttempts;

    @Field("questions")
    @Builder.Default
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    List<Question> questions = new ArrayList<>();

    public void addQuestion(Question question) {
        if (question == null) {
            return;
        }
        questions.removeIf(existing -> existing.getId() != null && existing.getId().equals(question.getId()));
        questions.add(question);
        question.setQuiz(this);
    }

    public void removeQuestion(Question question) {
        if (question == null) {
            return;
        }
        questions.removeIf(existing -> existing.getId() != null && existing.getId().equals(question.getId()));
        question.setQuiz(null);
    }
}
