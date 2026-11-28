package co.vidacruz.triage.infrastructure.web;

import java.lang.annotation.*;
import jakarta.validation.*;

@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = DiastolicaMenorQueSistolica.Validador.class)
public @interface DiastolicaMenorQueSistolica {

    String message() default "debe ser menor que presionSistolica";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};

    class Validador implements ConstraintValidator<DiastolicaMenorQueSistolica, RegistroPacienteRequest> {
        @Override
        public boolean isValid(RegistroPacienteRequest r, ConstraintValidatorContext ctx) {
            if (r == null || r.presionDiastolica() == null || r.presionSistolica() == null
                    || r.presionDiastolica() < r.presionSistolica()) {
                return true;
            }
            ctx.disableDefaultConstraintViolation();
            ctx.buildConstraintViolationWithTemplate(ctx.getDefaultConstraintMessageTemplate())
                    .addPropertyNode("presionDiastolica")
                    .addConstraintViolation();
            return false;
        }
    }
}