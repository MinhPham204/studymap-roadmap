package com.techmap.learning.exception;

import static org.assertj.core.api.Assertions.assertThat;

import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class LearningGlobalExceptionHandlerTest {
  @Test
  void quizEndpointsPreserveSharedStorageUnavailableStatus() {
    var response = new GlobalExceptionHandler().handlingSharedAppException(
        new AppException(ErrorCode.STORAGE_SERVICE_UNAVAILABLE));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody().getCode()).isEqualTo(ErrorCode.STORAGE_SERVICE_UNAVAILABLE.getCode());
  }
}
