package co.vidacruz.triage.domain;

import java.time.Instant;
import java.util.UUID;

/** Registro inmutable de auditoria clinica (RN-04). */
public record EntradaAuditoria(
        Long id,
        UUID pacienteId,
        Instant ocurridoEn,
        EstadoPaciente estadoAnterior,
        EstadoPaciente estadoNuevo,
        TipoEvento tipoEvento,
        String detalle,
        String correlationId) {

    public static EntradaAuditoria nueva(UUID pacienteId, Instant ocurridoEn, EstadoPaciente anterior,
                                         EstadoPaciente nuevo, TipoEvento tipo, String detalle, String correlationId) {
        return new EntradaAuditoria(null, pacienteId, ocurridoEn, anterior, nuevo, tipo, detalle, correlationId);
    }
}
