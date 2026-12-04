package com.techmap.learning.exception;

import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.techmap.learning.controller.QuestionController;
import com.techmap.learning.controller.QuizAttemptController;
import com.techmap.learning.controller.QuizController;
import com.techmap.learning.controller.StudentQuizAttemptController;
import com.techmap.learning.controller.StudentQuizController;
import com.techmap.learning.controller.FlashcardTeacherController;
import com.techmap.learning.dto.ApiResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(name = "learningGlobalExceptionHandler", assignableTypes = {
        QuizController.class,
        QuestionController.class,
        QuizAttemptController.class,
        StudentQuizController.class,
        StudentQuizAttemptController.class,
        FlashcardTeacherController.class,
        com.techmap.learning.controller.FlashcardStudentController.class
})
@Slf4j
public class GlobalExceptionHandler {

    /*
     * This method is address all exceptions
     */
    @ExceptionHandler(value = Exception.class)
    ResponseEntity<ApiResponse<Void>> handlingRuntimeException(Exception exception) {
        log.error("Unhandled exception in learning service", exception);
        ApiResponse<Void> apiResponse = ApiResponse.<Void>builder()
                .code(ErrorCode.UNCATEGORIZED_EXCEPTION.getCode())
                .message("Something went wrong while processing the request.")
                .build();
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(apiResponse);
    }

    /*
     * This method handles HTTP method not supported exceptions.
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ApiResponse<Void>> handlingMethodNotSupportedException(
            HttpRequestMethodNotSupportedException exception) {
        log.info(exception.getMessage());
        String message = String.format("Method '%s' is not supported. Supported methods: %s",
                exception.getMethod(),
                exception.getSupportedHttpMethods());
        ApiResponse<Void> apiResponse = ApiResponse.<Void>builder()
                .code(ErrorCode.METHOD_NOT_ALLOWED.getCode())
                .message(message)
                .build();
        return ResponseEntity.status(ErrorCode.METHOD_NOT_ALLOWED.getStatusCode()).body(apiResponse);
    }

    /*
     * This method is address for customize exception.
     */
    @ExceptionHandler(value = AppException.class)
    ResponseEntity<ApiResponse<Void>> handlingAppException(AppException exception) {
        ErrorCode errorCode = exception.getErrorCode();
        ApiResponse<Void> apiResponse = ApiResponse.<Void>builder().code(errorCode.getCode())
                .message(errorCode.getMessage())
                .build();
        return ResponseEntity.status(errorCode.getStatusCode()).body(apiResponse);
    }

    @ExceptionHandler(com.techmap.shared.exception.AppException.class)
    ResponseEntity<ApiResponse<Void>> handlingSharedAppException(com.techmap.shared.exception.AppException exception) {
        var errorCode = exception.getErrorCode();
        ApiResponse<Void> apiResponse = ApiResponse.<Void>builder()
                .code(errorCode.getCode()).message(errorCode.getMessage()).build();
        return ResponseEntity.status(errorCode.getStatusCode()).body(apiResponse);
    }

    @ExceptionHandler(VideoGateException.class)
    ResponseEntity<ApiResponse<java.util.List<VideoGateException.MissingVideo>>> handlingVideoGate(VideoGateException exception) {
        var code = ErrorCode.VIDEO_GATE_NOT_MET;
        return ResponseEntity.status(code.getStatusCode()).body(
                ApiResponse.<java.util.List<VideoGateException.MissingVideo>>builder()
                        .code(code.getCode()).message(code.getMessage()).result(exception.getMissingVideos()).build());
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ApiResponse<Void>> handlingAccessDeniedException(AccessDeniedException exception) {
        log.info("Access Denied: {}", exception.getMessage());
        ApiResponse<Void> apiResponse = ApiResponse.<Void>builder()
                .code(ErrorCode.ACCESS_DENIED.getCode())
                .message(ErrorCode.ACCESS_DENIED.getMessage())
                .build();
        return ResponseEntity.status(ErrorCode.ACCESS_DENIED.getStatusCode()).body(apiResponse);
    }

    /*
     * This handler is handle method argument in controller. It must be valid with
     * validator.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidationException(MethodArgumentNotValidException ex) {
        ApiResponse<Void> apiResponse = new ApiResponse<>();
        apiResponse.setCode(ErrorCode.METHOD_ARGUMENT_NOT_VALID.getCode());

        // address message
        String defaultMessage = ErrorCode.METHOD_ARGUMENT_NOT_VALID.getMessage();
        FieldError fieldError = ex.getFieldError();
        if (fieldError == null) { // Cannot catch the error
            apiResponse.setMessage(defaultMessage);
            return ResponseEntity.badRequest().body(apiResponse);
        }

        // custom message return to client.
        String errorMessage = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(error -> error.getDefaultMessage())
                .distinct()
                .collect(java.util.stream.Collectors.joining(". "));
        errorMessage = errorMessage.isBlank() ? defaultMessage : errorMessage;
        apiResponse.setMessage(errorMessage);
        return ResponseEntity.badRequest().body(apiResponse);
    }

    /*
     * This method is address for customize exception.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleInvalidEnum(HttpMessageNotReadableException ex) {
        String message = ErrorCode.METHOD_ARGUMENT_NOT_VALID.getMessage();

        Throwable cause = ex.getCause();
        if (cause instanceof InvalidFormatException ife) {
            // Kiểm tra kiểu lỗi có phải do Enum không
            if (ife.getTargetType().isEnum()) {
                Object invalidValue = ife.getValue();
                Object[] acceptedValues = ife.getTargetType().getEnumConstants();

                message = String.format(
                        "Invalid value '%s'. Accepted values are: %s",
                        invalidValue,
                        java.util.Arrays.toString(acceptedValues));
            }
        }

        ApiResponse<Void> apiResponse = ApiResponse.<Void>builder()
                .code(ErrorCode.METHOD_ARGUMENT_NOT_VALID.getCode())
                .message(message)
                .build();
        return ResponseEntity.badRequest().body(apiResponse);
    }
}
