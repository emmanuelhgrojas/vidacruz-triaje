package co.vidacruz.triage.infrastructure.web;

import com.fasterxml.jackson.annotation.JsonIgnore;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Cuerpo de POST /triage/pacientes con las validaciones de rango del enunciado. */
public record RegistroPacienteRequest(
        @NotBlank(message = "es obligatorio")
        @Size(min = 3, max = 100, message = "debe tener entre 3 y 100 caracteres")
        String nombreCompleto,

        @NotNull(message = "es obligatoria")
        @Min(value = 0, message = "debe estar entre 0 y 120 anos")
        @Max(value = 120, message = "debe estar entre 0 y 120 anos")
        Integer edad,

        @NotNull(message = "es obligatoria")
        @Min(value = 20, message = "debe estar entre 20 y 250 bpm")
        @Max(value = 250, message = "debe estar entre 20 y 250 bpm")
        Integer frecuenciaCardiaca,

        @NotNull(message = "es obligatoria")
        @Min(value = 60, message = "debe estar entre 60 y 260 mmHg")
        @Max(value = 260, message = "debe estar entre 60 y 260 mmHg")
        Integer presionSistolica,

        @NotNull(message = "es obligatoria")
        @Min(value = 30, message = "debe estar entre 30 y 160 mmHg")
        @Max(value = 160, message = "debe estar entre 30 y 160 mmHg")
        Integer presionDiastolica,

        @NotNull(message = "es obligatoria")
        @Min(value = 70, message = "debe estar entre 70 y 100 %")
        @Max(value = 100, message = "debe estar entre 70 y 100 %")
        Integer spo2,

        @NotNull(message = "es obligatoria")
        @DecimalMin(value = "34.0", message = "debe estar entre 34.0 y 42.0 C")
        @DecimalMax(value = "42.0", message = "debe estar entre 34.0 y 42.0 C")
        Double temperatura,

        @NotNull(message = "es obligatorio")
        @Min(value = 0, message = "debe estar entre 0 y 10")
        @Max(value = 10, message = "debe estar entre 0 y 10")
        Integer dolor,

        @NotNull(message = "es obligatorio")
        @Min(value = 3, message = "debe estar entre 3 y 15")
        @Max(value = 15, message = "debe estar entre 3 y 15")
        Integer gcs,

        @NotBlank(message = "es obligatoria")
        @Size(max = 500, message = "no puede superar 500 caracteres")
        String quejaPrincipal) {

    /** Regla cruzada: la diastolica siempre menor que la sistolica. Se reporta como campo presionDiastolica. */
    @JsonIgnore
    @AssertTrue(message = "debe ser menor que presionSistolica")
    public boolean isPresionDiastolica() {
        return presionDiastolica == null || presionSistolica == null || presionDiastolica < presionSistolica;
    }
}
