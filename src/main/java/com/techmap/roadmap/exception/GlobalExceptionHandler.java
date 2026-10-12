package com.techmap.roadmap.exception;

import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.techmap.roadmap.dto.ApiResponse;
import jakarta.validation.ConstraintViolation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;

import java.util.Map;
import java.util.Objects;

@Slf4j
public class GlobalExceptionHandler {
    private static final String MIN_ATTRIBUTE = "min";

    /*
     * This method is address all exceptions
     */
    @ExceptionHandler(value = Exception.class)
    ResponseEntity<ApiResponse> handlingRuntimeException(RuntimeException exception) {
        log.info(exception.getMessage());
        ApiResponse apiResponse = ApiResponse.builder()
                .code(ErrorCode.UNCATEGORIZED_EXCEPTION.getCode())
                .message(ErrorCode.UNCATEGORIZED_EXCEPTION.getMessage())
                .build();
        return ResponseEntity.badRequest().body(apiResponse);
    }

    /*
     * This method is address for customize exception.
     */
    @ExceptionHandler(value = AppException.class)
    ResponseEntity<ApiResponse> handlingAppException(AppException exception) {
        ErrorCode errorCode = exception.getErrorCode();
        ApiResponse apiResponse = ApiResponse.builder().code(errorCode.getCode())
                .message(errorCode.getMessage())
                .build();
        return ResponseEntity.status(errorCode.getStatusCode()).body(apiResponse);
    }

    /*
     * This handler is handle method argument in controller. It must be valid with
     * validator.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse> handleValidationException(MethodArgumentNotValidException ex) {
        ApiResponse apiResponse = new ApiResponse();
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
                .toList()
                .toString();
        errorMessage = errorMessage.isBlank() ? defaultMessage : errorMessage;
        apiResponse.setMessage(errorMessage);
        return ResponseEntity.badRequest().body(apiResponse);
    }

    /*
     * This method is address for customize exception.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse> handleInvalidEnum(HttpMessageNotReadableException ex) {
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

        ApiResponse apiResponse = ApiResponse.builder()
                .code(ErrorCode.METHOD_ARGUMENT_NOT_VALID.getCode())
                .message(message)
                .build();
        return ResponseEntity.badRequest().body(apiResponse);
    }
}
