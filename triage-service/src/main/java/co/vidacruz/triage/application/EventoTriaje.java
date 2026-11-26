package co.vidacruz.triage.application;

import java.time.Instant;
import java.util.UUID;

import co.vidacruz.triage.domain.EstadoPaciente;
import co.vidacruz.triage.domain.Paciente;
import co.vidacruz.triage.domain.TipoEvento;

/**
 * Contrato del mensaje publicado en {@code triaje.eventos} (JSON, schemaVersion 1).
 * Ver docs/eventos.md. Por minimizacion de datos personales no viaja el nombre ni los signos vitales.
 */
public record EventoTriaje(
        UUID eventId,
        String tipo,
        int schemaVersion,
        Instant ocurridoEn,
        UUID pacienteId,
        long version,
        String nivel,
        int prioridad,
        int slaMinutos,
        String estado,
        String estadoAnterior,
        boolean escalado,
        Instant fechaRegistro,
        String correlationId) {

    public static final int SCHEMA_VERSION = 1;

    public static EventoTriaje de(TipoEvento tipo, Paciente p, EstadoPaciente estadoAnterior, Instant ocurridoEn,
                                  String correlationId) {
        return new EventoTriaje(UUID.randomUUID(), tipo.codigo(), SCHEMA_VERSION, ocurridoEn, p.id(), p.version(),
                p.nivel().name(), p.nivel().prioridad(), p.slaMinutos(), p.estado().name(),
                estadoAnterior != null ? estadoAnterior.name() : null, p.escalado(), p.fechaRegistro(),
                correlationId);
    }
}
