package com.techmap.shared.exception;

import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.techmap.classes.ClassController;
import com.techmap.classes.ClassGroupController;
import com.techmap.classes.ClassAnnouncementController;
import com.techmap.learning.controller.AssignmentQueryController;
import com.techmap.learning.controller.StudentAssignmentController;
import com.techmap.learning.controller.TeacherAssignmentController;
import com.techmap.roadmap.controller.RoadMapAccessPermissionController;
import com.techmap.roadmap.controller.RoadMapController;
import com.techmap.roadmap.controller.RoadmapGlossaryController;
import com.techmap.roadmap.controller.RoadmapCategoryController;
import com.techmap.roadmap.controller.RoadmapInteractionController;
import com.techmap.roadmap.controller.RoadmapNoteController;
import com.techmap.roadmap.controller.RoadmapProgressTrackingController;
import com.techmap.roadmap.controller.RoadmapDraftController;
import com.techmap.roadmap.controller.RoadmapVersionController;
import com.techmap.shared.dto.ApiResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

@ControllerAdvice(name = "sharedGlobalExceptionHandler", assignableTypes = {
    ClassController.class,
    ClassGroupController.class,
    ClassAnnouncementController.class,
    com.techmap.classes.PublishedVersionController.class,
    com.techmap.classes.ClassAllocationController.class,
    com.techmap.classes.AssignedRoadmapController.class,
    com.techmap.classes.AllocationLearningController.class,
    com.techmap.classes.StudyController.class,
    com.techmap.classes.ClassDashboardController.class,
    com.techmap.classes.LearningAlertController.class,
    com.techmap.learning.controller.FlashcardStudentController.class,
    RoadMapController.class,
    RoadMapAccessPermissionController.class,
    RoadmapCategoryController.class,
    RoadmapInteractionController.class,
    RoadmapNoteController.class,
    RoadmapGlossaryController.class,
    RoadmapProgressTrackingController.class,
    RoadmapDraftController.class,
    RoadmapVersionController.class,
    AssignmentQueryController.class,
    TeacherAssignmentController.class,
    StudentAssignmentController.class
})
@Slf4j
public class GlobalExceptionHandler {

  @ExceptionHandler(com.techmap.learning.exception.AppException.class)
  ResponseEntity<ApiResponse<Void>> learningError(com.techmap.learning.exception.AppException exception) {
    var code = exception.getErrorCode();
    return ResponseEntity.status(code.getStatusCode()).body(ApiResponse.<Void>builder().code(code.getCode()).message(code.getMessage()).build());
  }

  @ExceptionHandler(org.springframework.dao.OptimisticLockingFailureException.class)
  ResponseEntity<ApiResponse<Void>> allocationConflict(org.springframework.dao.OptimisticLockingFailureException exception) {
    return ResponseEntity.status(409).body(ApiResponse.<Void>builder().code(ErrorCode.ALLOCATION_CONFLICT.getCode())
        .message(ErrorCode.ALLOCATION_CONFLICT.getMessage()).build());
  }

  /*
   * This method handles Spring Security AccessDeniedException
   * (from @PreAuthorize)
   */
  @ExceptionHandler(value = AccessDeniedException.class)
  ResponseEntity<ApiResponse<Void>> handlingAccessDeniedException(AccessDeniedException exception) {
    log.info("Access Denied: {}", exception.getMessage());
    ApiResponse<Void> apiResponse = ApiResponse.<Void>builder()
        .code(ErrorCode.FORBIDDEN.getCode())
        .message(ErrorCode.FORBIDDEN.getMessage())
        .build();
    return ResponseEntity.status(ErrorCode.FORBIDDEN.getStatusCode()).body(apiResponse);
  }

  /*
   * This method is address all exceptions
   */
  @ExceptionHandler(value = Exception.class)
  ResponseEntity<ApiResponse<Void>> handlingRuntimeException(RuntimeException exception) {
    log.info(exception.getMessage());
    ApiResponse<Void> apiResponse = ApiResponse.<Void>builder()
        .code(ErrorCode.UNCATEGORIZED_EXCEPTION.getCode())
        .message(ErrorCode.UNCATEGORIZED_EXCEPTION.getMessage())
        .build();
    return ResponseEntity.badRequest().body(apiResponse);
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
