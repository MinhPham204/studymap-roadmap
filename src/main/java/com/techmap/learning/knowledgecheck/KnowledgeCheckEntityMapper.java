package com.techmap.learning.knowledgecheck;

import com.techmap.learning.entity.FlashcardSet;
import com.techmap.learning.entity.Option;
import com.techmap.learning.entity.Question;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.enums.QuestionType;
import java.util.ArrayList;

/** Embeds existing learning models in private draft storage; never writes learner repositories. */
public final class KnowledgeCheckEntityMapper {
    private KnowledgeCheckEntityMapper() {}

    public static StoredDraft map(KnowledgeCheckDraft draft) {
        Quiz quiz = null;
        if (draft.quiz().isPresent()) {
            quiz = Quiz.builder().title("Knowledge check").teacherId(draft.ownerId())
                    .roadmapId(draft.source().roadmapId()).nodeId(draft.source().nodeId()).visible(false).build();
            quiz.setId(draft.id() + ":quiz");
            var questions = new ArrayList<Question>();
            for (var item : draft.quiz().orElseThrow().questions()) {
                var question = Question.builder().quizId(quiz.getId()).questionText(item.prompt())
                        .questionType(QuestionType.valueOf(item.type().name())).correctAnswer(item.answer())
                        .explanation(item.explanation()).orderIndex(questions.size()).build();
                question.setId(item.id());
                var options = new ArrayList<Option>();
                for (var choice : item.options()) {
                    var option = Option.builder().questionId(item.id()).optionText(choice.text())
                            .isCorrect(choice.correct()).orderIndex(options.size()).build();
                    option.setId(choice.id()); options.add(option);
                }
                question.setOptions(options); questions.add(question);
            }
            quiz.setQuestions(questions);
        }
        FlashcardSet cards = null;
        if (draft.flashcards().isPresent()) {
            cards = FlashcardSet.builder().title("Knowledge check cards").teacherId(draft.ownerId())
                    .roadmapId(draft.source().roadmapId()).nodeId(draft.source().nodeId()).visible(false).build();
            cards.setId(draft.id() + ":flashcards");
            var values = new ArrayList<FlashcardSet.Card>();
            for (var item : draft.flashcards().orElseThrow().cards()) {
                values.add(FlashcardSet.Card.builder().id(item.id()).frontContent(item.prompt())
                        .backContent(item.answer()).hint(item.explanation()).orderIndex(values.size()).build());
            }
            cards.setCards(values);
        }
        return new StoredDraft(draft, quiz, cards, null, null);
    }

    public record StoredDraft(KnowledgeCheckDraft draft, Quiz quiz, FlashcardSet flashcards,
                              Boolean quizRequiredDefault, Boolean flashcardRequiredDefault) {}
}
