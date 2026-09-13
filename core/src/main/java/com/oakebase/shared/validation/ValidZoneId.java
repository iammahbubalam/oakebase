package com.oakebase.shared.validation;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;
import java.time.DateTimeException;
import java.time.ZoneId;

import static java.lang.annotation.ElementType.ANNOTATION_TYPE;
import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.ElementType.RECORD_COMPONENT;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

/**
 * The value must be a real IANA zone id — {@code Asia/Dhaka}, not {@code Asia/Nowhere}.
 *
 * <p>Exists so a bad zone is a {@code 400} naming the offending field, rather than reaching the
 * aggregate and coming back as a generic validation failure with no field attached. The aggregate
 * keeps its own check: it is the backstop for callers that never touch HTTP — the seed migration,
 * a scheduled job, an import routine.
 *
 * <p>A zone is not decoration. Accounting reads it to decide which fiscal period a timestamp falls
 * in; a wrong one silently puts every late-evening transaction in Dhaka into the following day.
 *
 * <p>Null and blank pass. Requiring a value is {@code @NotBlank}'s job, and a constraint that
 * quietly does two things is a constraint nobody can reason about.
 */
@Documented
@Target({FIELD, PARAMETER, RECORD_COMPONENT, ANNOTATION_TYPE})
@Retention(RUNTIME)
@Constraint(validatedBy = ValidZoneId.Validator.class)
public @interface ValidZoneId {

    String message() default "must be a valid IANA time zone id, such as Asia/Dhaka";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<ValidZoneId, String> {

        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            if (value == null || value.isBlank()) {
                return true;
            }
            try {
                ZoneId.of(value.trim());
                return true;
            } catch (DateTimeException e) {
                return false;
            }
        }
    }
}
