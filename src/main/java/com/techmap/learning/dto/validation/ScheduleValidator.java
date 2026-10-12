package com.techmap.learning.dto.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;

import java.time.LocalDateTime;

/**
 * Validator for @ValidSchedule annotation.
 * Validates that startDate is before endDate when both are provided.
 */
public class ScheduleValidator implements ConstraintValidator<ValidSchedule, Object> {

  private String startDateField;
  private String endDateField;

  @Override
  public void initialize(ValidSchedule constraintAnnotation) {
    this.startDateField = constraintAnnotation.startDateField();
    this.endDateField = constraintAnnotation.endDateField();
  }

  @Override
  public boolean isValid(Object value, ConstraintValidatorContext context) {
    if (value == null) {
      return true;
    }

    BeanWrapper beanWrapper = new BeanWrapperImpl(value);
    LocalDateTime startDate = (LocalDateTime) beanWrapper.getPropertyValue(startDateField);
    LocalDateTime endDate = (LocalDateTime) beanWrapper.getPropertyValue(endDateField);

    if (startDate == null || endDate == null) {
      return true;
    }

    return startDate.isBefore(endDate);
  }
}
