package co.vidacruz.alertas.domain;

import java.time.Instant;
import java.util.UUID;

/** Campos de triaje.eventos que interesan a alertas (tolerant reader). */
public record EventoEscalamiento(
        UUID eventId,
        String tipo,
        UUID pacienteId,
        String nivel,
        int prioridad,
        int slaMinutos,
        Instant ocurridoEn,
        Instant fechaRegistro,
        String correlationId) {

    public static final String TIPO = "paciente_escalado";

    public boolean esEscalamiento() {
        return TIPO.equals(tipo) && eventId != null && pacienteId != null && ocurridoEn != null
                && fechaRegistro != null;
    }
}
