package com.techmap.learning.dto.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Validation annotation to ensure startDate is before endDate.
 * Applied at class level to validate cross-field constraints.
 */
@Documented
@Constraint(validatedBy = ScheduleValidator.class)
@Target({ ElementType.TYPE })
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidSchedule {

  String message() default "Start date must be before end date";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  String startDateField() default "startDate";

  String endDateField() default "endDate";
}
