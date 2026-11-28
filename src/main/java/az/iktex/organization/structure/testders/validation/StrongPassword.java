package az.iktex.organization.structure.testders.validation;

import az.iktex.organization.structure.testders.enums.ValidationMessage.Keys;
import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.*;

@Documented
@Constraint(validatedBy = StrongPasswordValidator.class)
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER, ElementType.ANNOTATION_TYPE, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
public @interface StrongPassword {
    String message() default Keys.PASSWORD_STRONG;
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}
