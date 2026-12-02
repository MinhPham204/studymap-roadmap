package com.techmap.shared.exception;

import static org.assertj.core.api.Assertions.assertThat;

import com.techmap.classes.ClassActivityPlacementController;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ControllerAdvice;

class GlobalExceptionHandlerTest {
    @Test
    void classActivityPlacementControllerUsesTheExistingBusinessExceptionAdvice() {
        ControllerAdvice advice = GlobalExceptionHandler.class.getAnnotation(ControllerAdvice.class);
        assertThat(advice).isNotNull();
        assertThat(advice.assignableTypes()).contains(ClassActivityPlacementController.class);

        var response = new GlobalExceptionHandler().handlingAppException(
                new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo(ErrorCode.CANNOT_ACCESS_RESOURCE.getCode());
        assertThat(response.getBody().getMessage()).isEqualTo(ErrorCode.CANNOT_ACCESS_RESOURCE.getMessage());
    }
}
