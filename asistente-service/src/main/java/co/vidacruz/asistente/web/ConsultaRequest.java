package co.vidacruz.asistente.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ConsultaRequest(
        @NotBlank(message = "es obligatoria")
        @Size(min = 5, max = 1000, message = "debe tener entre 5 y 1000 caracteres")
        String pregunta) {
}
