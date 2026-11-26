package co.vidacruz.triage.infrastructure.persistence;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import co.vidacruz.triage.application.EventoTriaje;
import co.vidacruz.triage.application.port.OutboxRepository;
import io.r2dbc.postgresql.codec.Json;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
public class OutboxR2dbcRepository implements OutboxRepository {

    public record MensajeOutbox(long seq, UUID eventId, UUID aggregateId, String tipo, String payload) {
    }

    private final DatabaseClient db;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    OutboxR2dbcRepository(DatabaseClient db, ObjectMapper objectMapper, Clock clock) {
        this.db = db;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Override
    public Mono<Void> guardar(EventoTriaje evento) {
        return Mono.fromCallable(() -> serializar(evento))
                .flatMap(json -> db.sql("""
                                INSERT INTO outbox_eventos (event_id, aggregate_id, tipo, payload, creado_en)
                                VALUES (:eventId, :aggregateId, :tipo, :payload, :creadoEn)
                                """)
                        .bind("eventId", evento.eventId())
                        .bind("aggregateId", evento.pacienteId())
                        .bind("tipo", evento.tipo())
                        .bind("payload", Json.of(json))
                        .bind("creadoEn", PacienteR2dbcRepository.aOffset(clock.instant()))
                        .fetch().rowsUpdated())
                .then();
    }

    /** Debe invocarse dentro de una transaccion: bloquea el lote para esta replica (SKIP LOCKED). */
    public Flux<MensajeOutbox> bloquearPendientes(int lote) {
        return db.sql("""
                        SELECT seq, event_id, aggregate_id, tipo, payload
                          FROM outbox_eventos
                         WHERE publicado_en IS NULL
                         ORDER BY seq
                         LIMIT :lote
                         FOR UPDATE SKIP LOCKED
                        """)
                .bind("lote", lote)
                .map(r -> new MensajeOutbox(
                        r.get("seq", Long.class),
                        r.get("event_id", UUID.class),
                        r.get("aggregate_id", UUID.class),
                        r.get("tipo", String.class),
                        r.get("payload", Json.class).asString()))
                .all();
    }

    public Mono<Long> marcarPublicados(List<Long> secuencias, Instant ahora) {
        if (secuencias.isEmpty()) {
            return Mono.just(0L);
        }
        return db.sql("UPDATE outbox_eventos SET publicado_en = :ahora WHERE seq = ANY(:secuencias)")
                .bind("ahora", PacienteR2dbcRepository.aOffset(ahora))
                .bind("secuencias", secuencias.toArray(Long[]::new))
                .fetch().rowsUpdated();
    }

    public Mono<Long> contarPendientes() {
        return db.sql("SELECT COUNT(*) AS n FROM outbox_eventos WHERE publicado_en IS NULL")
                .map(r -> r.get("n", Long.class))
                .one();
    }

    private String serializar(EventoTriaje evento) throws JsonProcessingException {
        return objectMapper.writeValueAsString(evento);
    }
}
