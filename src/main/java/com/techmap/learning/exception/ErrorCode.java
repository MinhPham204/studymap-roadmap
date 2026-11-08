package com.techmap.learning.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/*
 * Error start with 3 is error for all learning services.
 * */
@Getter
public enum ErrorCode {
    UNCATEGORIZED_EXCEPTION(9999, "Uncategorized error", HttpStatus.INTERNAL_SERVER_ERROR),

    // Authentication & Authorization errors
    UNAUTHENTICATED(3001, "Unauthenticated", HttpStatus.UNAUTHORIZED),
    ACCESS_DENIED(3002, "You do not have access to this resource", HttpStatus.FORBIDDEN),

    // Validation errors
    METHOD_ARGUMENT_NOT_VALID(3003, "Argument not valid", HttpStatus.BAD_REQUEST),
    INVALID_REQUEST(3004, "Invalid request", HttpStatus.BAD_REQUEST),
    METHOD_NOT_ALLOWED(3005, "Method not allowed", HttpStatus.METHOD_NOT_ALLOWED),

    // Course related errors
    COURSE_NOT_FOUND(3101, "Course not found", HttpStatus.NOT_FOUND),
    COURSE_ALREADY_EXISTS(3102, "Course already exists", HttpStatus.BAD_REQUEST),
    COURSE_NOT_AVAILABLE(3103, "Course is not available", HttpStatus.BAD_REQUEST),

    // Lesson related errors
    LESSON_NOT_FOUND(3201, "Lesson not found", HttpStatus.NOT_FOUND),
    LESSON_ALREADY_EXISTS(3202, "Lesson already exists", HttpStatus.BAD_REQUEST),
    LESSON_NOT_ACCESSIBLE(3203, "Lesson is not accessible", HttpStatus.FORBIDDEN),

    // Enrollment related errors
    ENROLLMENT_NOT_FOUND(3301, "Enrollment not found", HttpStatus.NOT_FOUND),
    ALREADY_ENROLLED(3302, "User is already enrolled in this course", HttpStatus.BAD_REQUEST),
    NOT_ENROLLED(3303, "User is not enrolled in this course", HttpStatus.BAD_REQUEST),

    // Progress related errors
    PROGRESS_NOT_FOUND(3401, "Progress record not found", HttpStatus.NOT_FOUND),
    INVALID_PROGRESS_VALUE(3402, "Invalid progress value", HttpStatus.BAD_REQUEST),

    // Quiz/Assessment related errors
    QUIZ_NOT_FOUND(3501, "Quiz not found", HttpStatus.NOT_FOUND),
    QUIZ_ALREADY_SUBMITTED(3502, "Quiz has already been submitted", HttpStatus.BAD_REQUEST),
    QUIZ_TIME_EXPIRED(3503, "Quiz time has expired", HttpStatus.BAD_REQUEST),
    QUIZ_NOT_OWNED(3509, "You do not have permission to manage this quiz", HttpStatus.FORBIDDEN),
    QUIZ_CANNOT_DELETE(3510, "Quiz cannot be deleted. Only draft quizzes can be deleted", HttpStatus.BAD_REQUEST),
    QUIZ_TITLE_REQUIRED(3511, "Quiz title is required", HttpStatus.BAD_REQUEST),
    QUIZ_NOT_DRAFT(3512, "Quiz must be in DRAFT status to perform this action", HttpStatus.BAD_REQUEST),
    QUIZ_NOT_PUBLISHED(3513, "Quiz must be in PUBLISHED status to perform this action", HttpStatus.BAD_REQUEST),
    QUIZ_NO_QUESTIONS(3514, "Quiz must have at least one question to be published", HttpStatus.BAD_REQUEST),
    QUIZ_ALREADY_DELETED(3515, "Quiz has already been deleted", HttpStatus.BAD_REQUEST),
    QUIZ_ROADMAP_REQUIRED(3516, "A roadmap is required for every quiz", HttpStatus.BAD_REQUEST),
    QUIZ_NODE_NOT_FOUND(3517, "The selected node could not be found", HttpStatus.NOT_FOUND),
    QUIZ_NODE_ROADMAP_MISMATCH(3518, "The selected node does not belong to this roadmap", HttpStatus.BAD_REQUEST),

    // Quiz Attempt related errors
    QUIZ_NOT_AVAILABLE(3520, "Quiz is not currently available", HttpStatus.BAD_REQUEST),
    QUIZ_NOT_STARTED(3521, "Quiz has not started yet", HttpStatus.BAD_REQUEST),
    QUIZ_EXPIRED(3522, "Quiz has ended", HttpStatus.BAD_REQUEST),
    MAX_ATTEMPTS_EXCEEDED(3523, "Maximum attempts reached", HttpStatus.BAD_REQUEST),
    ATTEMPT_IN_PROGRESS(3524, "An attempt is already in progress", HttpStatus.CONFLICT),
    ATTEMPT_NOT_FOUND(3525, "Quiz attempt not found", HttpStatus.NOT_FOUND),
    ATTEMPT_ALREADY_SUBMITTED(3526, "Attempt has already been submitted", HttpStatus.BAD_REQUEST),
    INVALID_SCHEDULE(3527, "Start date must be before end date", HttpStatus.BAD_REQUEST),
    ATTEMPT_EXPIRED(3528, "Quiz attempt has expired", HttpStatus.BAD_REQUEST),
    VIDEO_GATE_NOT_MET(3529, "Required videos have not been watched enough", HttpStatus.CONFLICT),

    // Question related errors
    QUESTION_NOT_FOUND(3530, "Question not found", HttpStatus.NOT_FOUND),
    QUESTION_TEXT_REQUIRED(3531, "Question text is required", HttpStatus.BAD_REQUEST),
    QUESTION_TYPE_REQUIRED(3532, "Question type is required", HttpStatus.BAD_REQUEST),
    INVALID_OPTIONS_COUNT(3533, "Invalid number of options for question type", HttpStatus.BAD_REQUEST),
    NO_CORRECT_OPTION(3534, "Question must have exactly one correct option", HttpStatus.BAD_REQUEST),
    CORRECT_ANSWER_REQUIRED(3535, "Correct answer is required for short answer questions", HttpStatus.BAD_REQUEST),
    QUIZ_NOT_EDITABLE(3536, "Quiz must be in DRAFT status to modify questions", HttpStatus.BAD_REQUEST),
    BATCH_SIZE_EXCEEDED(3537, "Cannot create more than 50 questions in a single batch", HttpStatus.BAD_REQUEST),

    // Flashcard related errors
    FLASHCARD_SET_NOT_FOUND(3540, "Flashcard set not found", HttpStatus.NOT_FOUND),
    FLASHCARD_SET_NOT_OWNED(3541, "You do not have permission to manage this flashcard set", HttpStatus.FORBIDDEN),
    FLASHCARD_SET_NOT_AVAILABLE(3542, "Flashcard set is not currently available", HttpStatus.BAD_REQUEST),
    FLASHCARD_CARD_NOT_FOUND(3543, "Flashcard not found", HttpStatus.NOT_FOUND),
    FLASHCARD_SESSION_NOT_FOUND(3544, "Flashcard study session not found", HttpStatus.NOT_FOUND),
    FLASHCARD_IMPORT_INVALID(3545, "Flashcard import file is invalid", HttpStatus.BAD_REQUEST),

    // Service communication errors
    ROADMAP_SERVICE_UNAVAILABLE(3550, "Roadmap service is temporarily unavailable", HttpStatus.SERVICE_UNAVAILABLE),
    ROADMAP_NOT_FOUND(3551, "Roadmap not found", HttpStatus.NOT_FOUND),

    // Certificate related errors
    CERTIFICATE_NOT_FOUND(3601, "Certificate not found", HttpStatus.NOT_FOUND),
    CERTIFICATE_NOT_EARNED(3602, "Certificate has not been earned yet", HttpStatus.BAD_REQUEST),
    LEARNING_ASSET_IMMUTABLE(3620, "This learning asset is attached to Published content or a class allocation. Duplicate it to make changes.", HttpStatus.CONFLICT),
    ;

    ErrorCode(int code, String message, HttpStatusCode statusCode) {
        this.code = code;
        this.message = message;
        this.statusCode = statusCode;
    }

    private final int code;
    private final String message;
    private final HttpStatusCode statusCode;
}
