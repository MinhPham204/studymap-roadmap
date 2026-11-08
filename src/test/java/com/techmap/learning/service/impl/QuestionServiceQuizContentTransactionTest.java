package com.techmap.learning.service.impl;

import com.techmap.learning.dto.request.SaveQuizContentRequest;
import com.techmap.learning.entity.Option;
import com.techmap.learning.entity.Question;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.enums.QuestionType;
import com.techmap.learning.mapper.QuizMapper;
import com.techmap.learning.repository.QuestionRepository;
import com.techmap.learning.repository.QuizRepository;
import com.techmap.learning.service.QuestionService;
import com.techmap.learning.service.RoadmapAssetMutationGuard;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;
import org.springframework.data.mongodb.repository.support.MongoRepositoryFactory;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.aop.framework.ProxyFactory;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuestionServiceQuizContentTransactionTest {
    private static MongoDBContainer mongoContainer;
    private static SimpleMongoClientDatabaseFactory databaseFactory;
    private static MongoTemplate mongo;
    private static QuizRepository quizzes;
    private static QuestionRepository persistedQuestions;
    private static QuestionService service;

    @BeforeAll
    static void startMongoReplicaSet() {
        String externalMongoUri = System.getenv("QUIZ_TRANSACTION_TEST_MONGODB_URI");
        if (externalMongoUri != null && !externalMongoUri.isBlank()) {
            databaseFactory = new SimpleMongoClientDatabaseFactory(externalMongoUri);
        } else {
            Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(),
                    "Docker is required for the disposable Mongo transaction test");
            mongoContainer = new MongoDBContainer(DockerImageName.parse("mongo:7"));
            mongoContainer.start();
            databaseFactory = new SimpleMongoClientDatabaseFactory(mongoContainer.getReplicaSetUrl("quiz_txn_test"));
        }
        mongo = new MongoTemplate(databaseFactory);
        MongoRepositoryFactory repositories = new MongoRepositoryFactory(mongo);
        quizzes = repositories.getRepository(QuizRepository.class);
        persistedQuestions = repositories.getRepository(QuestionRepository.class);
        service = buildTransactionalService(repositories);
        saveInitialContent();
    }

    @AfterAll
    static void stopMongoReplicaSet() throws Exception {
        if (databaseFactory != null) databaseFactory.destroy();
        if (mongoContainer != null) mongoContainer.stop();
    }

    @Test
    void rollsBackQuizAndQuestionWhenQuestionWriteFailsAfterPartialMongoWrite() {
        SaveQuizContentRequest request = SaveQuizContentRequest.builder().title("after")
                .questions(List.of(SaveQuizContentRequest.QuestionContent.builder().id("question-1")
                        .questionText("after question").questionType(QuestionType.MULTIPLE_CHOICE).points(2)
                        .options(List.of(
                                SaveQuizContentRequest.OptionContent.builder().id("option-1").optionText("A after")
                                        .isCorrect(true).imageUrl("/file/new-image/download").build(),
                                SaveQuizContentRequest.OptionContent.builder().id("option-2").optionText("B")
                                        .isCorrect(false).build()))
                        .build())).build();

        assertThatThrownBy(() -> service.saveQuizContent("quiz-1", request, "teacher-1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("simulated question persistence failure");

        Quiz storedQuiz = quizzes.findById("quiz-1").orElseThrow();
        Question storedQuestion = persistedQuestions.findById("question-1").orElseThrow();
        assertThat(storedQuiz.getTitle()).isEqualTo("before");
        assertThat(storedQuestion.getQuestionText()).isEqualTo("before question");
        assertThat(storedQuestion.getOptions()).extracting(Option::getOptionText).containsExactly("A", "B");
        assertThat(storedQuestion.getOptions()).extracting(Option::getImageUrl).containsExactly("/file/old-image/download", null);
    }

    private static QuestionService buildTransactionalService(MongoRepositoryFactory repositories) {
        QuestionRepository questionWriter = mock(QuestionRepository.class);
        QuestionRepository questionReader = repositories.getRepository(QuestionRepository.class);
        when(questionWriter.findByQuizIdAndDeletedFalse("quiz-1")).thenAnswer(
                ignored -> questionReader.findByQuizIdAndDeletedFalse("quiz-1"));
        when(questionWriter.saveAll(anyList())).thenAnswer(invocation -> {
            questionReader.saveAll(invocation.getArgument(0));
            throw new IllegalStateException("simulated question persistence failure");
        });

        QuestionServiceImpl target = new QuestionServiceImpl(
                repositories.getRepository(QuizRepository.class), questionWriter,
                new RoadmapAssetMutationGuard(mongo), mock(QuizMapper.class));
        ProxyFactory proxyFactory = new ProxyFactory(target);
        proxyFactory.setProxyTargetClass(true);
        proxyFactory.addAdvice(new TransactionInterceptor(new MongoTransactionManager(databaseFactory),
                new AnnotationTransactionAttributeSource()));
        return (QuestionService) proxyFactory.getProxy();
    }

    private static void saveInitialContent() {
        Quiz quiz = new Quiz();
        quiz.setId("quiz-1"); quiz.setTeacherId("teacher-1"); quiz.setTitle("before"); quiz.setVisible(false);
        quizzes.save(quiz);
        Question question = new Question();
        question.setId("question-1"); question.setQuizId("quiz-1"); question.setQuestionText("before question");
        question.setQuestionType(QuestionType.MULTIPLE_CHOICE); question.setPoints(1); question.setOrderIndex(1);
        Option first = new Option(); first.setId("option-1"); first.setOptionText("A");
        first.setIsCorrect(true); first.setOrderIndex(0); first.setImageUrl("/file/old-image/download"); first.setQuestion(question);
        Option second = new Option(); second.setId("option-2"); second.setOptionText("B");
        second.setIsCorrect(false); second.setOrderIndex(1); second.setQuestion(question);
        question.setOptions(List.of(first, second));
        persistedQuestions.save(question);
    }
}
