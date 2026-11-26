package co.vidacruz.triage.infrastructure.persistence;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import co.vidacruz.triage.application.port.AuditoriaRepository;
import co.vidacruz.triage.domain.EntradaAuditoria;
import co.vidacruz.triage.domain.EstadoPaciente;
import co.vidacruz.triage.domain.TipoEvento;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
class AuditoriaR2dbcRepository implements AuditoriaRepository {

    private final DatabaseClient db;

    AuditoriaR2dbcRepository(DatabaseClient db) {
        this.db = db;
    }

    @Override
    public Mono<Void> registrar(EntradaAuditoria e) {
        var spec = db.sql("""
                        INSERT INTO auditoria (paciente_id, ocurrido_en, estado_anterior, estado_nuevo, tipo_evento,
                                               detalle, correlation_id)
                        VALUES (:pacienteId, :ocurridoEn, :anterior, :nuevo, :tipo, :detalle, :correlationId)
                        """)
                .bind("pacienteId", e.pacienteId())
                .bind("ocurridoEn", PacienteR2dbcRepository.aOffset(e.ocurridoEn()))
                .bind("nuevo", e.estadoNuevo().name())
                .bind("tipo", e.tipoEvento().name());
        spec = e.estadoAnterior() != null ? spec.bind("anterior", e.estadoAnterior().name())
                : spec.bindNull("anterior", String.class);
        spec = e.detalle() != null ? spec.bind("detalle", e.detalle()) : spec.bindNull("detalle", String.class);
        spec = e.correlationId() != null ? spec.bind("correlationId", e.correlationId())
                : spec.bindNull("correlationId", String.class);
        return spec.fetch().rowsUpdated().then();
    }

    @Override
    public Flux<EntradaAuditoria> listarPorPaciente(UUID pacienteId) {
        return db.sql("""
                        SELECT id, paciente_id, ocurrido_en, estado_anterior, estado_nuevo, tipo_evento, detalle,
                               correlation_id
                          FROM auditoria
                         WHERE paciente_id = :pacienteId
                         ORDER BY id
                        """)
                .bind("pacienteId", pacienteId)
                .map(r -> {
                    String anterior = r.get("estado_anterior", String.class);
                    return new EntradaAuditoria(
                            r.get("id", Long.class),
                            r.get("paciente_id", UUID.class),
                            PacienteR2dbcRepository.instante(r.get("ocurrido_en", OffsetDateTime.class)),
                            anterior != null ? EstadoPaciente.valueOf(anterior) : null,
                            EstadoPaciente.valueOf(r.get("estado_nuevo", String.class)),
                            TipoEvento.valueOf(r.get("tipo_evento", String.class)),
                            r.get("detalle", String.class),
                            r.get("correlation_id", String.class));
                })
                .all();
    }
}
