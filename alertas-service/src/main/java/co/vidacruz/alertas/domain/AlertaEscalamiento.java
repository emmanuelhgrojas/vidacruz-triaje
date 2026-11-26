package co.vidacruz.alertas.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Alerta para el equipo medico. Deliberadamente sin datos personales del paciente (nombre, signos):
 * el canal (Teams/Slack/pantallas) no es un sistema clinico; el medico abre el detalle en triage.
 */
public record AlertaEscalamiento(
        UUID id,
        UUID pacienteId,
        String nivel,
        int prioridad,
        int slaMinutos,
        long minutosEspera,
        Instant fechaRegistro,
        Instant escaladoEn,
        String mensaje,
        String enlaceDetalle,
        String correlationId) {

    public static AlertaEscalamiento desde(EventoEscalamiento e, String triageUrlPublica) {
        long espera = Duration.between(e.fechaRegistro(), e.ocurridoEn()).toMinutes();
        String mensaje = "Paciente ESCALADO - nivel %s (prioridad %d): lleva %d min sin entrar a consulta (SLA %d min)."
                .formatted(e.nivel(), e.prioridad(), espera, e.slaMinutos());
        return new AlertaEscalamiento(e.eventId(), e.pacienteId(), e.nivel(), e.prioridad(), e.slaMinutos(), espera,
                e.fechaRegistro(), e.ocurridoEn(), mensaje,
                triageUrlPublica.replaceAll("/+$", "") + "/triage/pacientes/" + e.pacienteId(), e.correlationId());
    }
}
