package co.vidacruz.triage.infrastructure.web;

import co.vidacruz.triage.domain.EstadoPaciente;
import jakarta.validation.constraints.NotNull;

public record CambioEstadoRequest(
        @NotNull(message = "es obligatorio (REGISTRADO, EN_CONSULTA o ALTA)") EstadoPaciente estado) {
}
