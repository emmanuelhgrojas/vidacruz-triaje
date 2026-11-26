package co.vidacruz.triage.infrastructure.messaging;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import co.vidacruz.platform.kafka.KafkaClientProperties;
import co.vidacruz.triage.application.EventoTriaje;
import co.vidacruz.triage.application.TriageProperties;
import co.vidacruz.triage.infrastructure.persistence.OutboxR2dbcRepository;
import co.vidacruz.triage.infrastructure.persistence.OutboxR2dbcRepository.MensajeOutbox;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.kafka.sender.KafkaSender;
import reactor.kafka.sender.SenderRecord;

/**
 * Publica un lote del outbox en Kafka. Clave = pacienteId (orden por paciente dentro de la
 * particion). Solo se marcan como publicados los mensajes confirmados por el broker; si algo falla la
 * transaccion se revierte y el lote se reintenta (at-least-once; consumidores idempotentes por version).
 */
@Component
public class OutboxPublicador {

    private final OutboxR2dbcRepository outbox;
    private final KafkaSender<String, String> sender;
    private final KafkaClientProperties kafka;
    private final TriageProperties propiedades;
    private final Clock clock;
    private final Counter publicados;

    public OutboxPublicador(OutboxR2dbcRepository outbox, KafkaSender<String, String> sender,
                            KafkaClientProperties kafka, TriageProperties propiedades, Clock clock,
                            MeterRegistry registry) {
        this.outbox = outbox;
        this.sender = sender;
        this.kafka = kafka;
        this.propiedades = propiedades;
        this.clock = clock;
        this.publicados = Counter.builder("triage.outbox.publicados")
                .description("Eventos publicados en Kafka desde el outbox").register(registry);
    }

    /** @return cantidad de eventos publicados en este lote. */
    @Transactional
    public Mono<Integer> publicarLote() {
        return outbox.bloquearPendientes(propiedades.outbox().lote())
                .collectList()
                .flatMap(mensajes -> {
                    if (mensajes.isEmpty()) {
                        return Mono.just(0);
                    }
                    return sender.send(Flux.fromIterable(mensajes).map(this::aRegistro))
                            .concatMap(r -> r.exception() == null
                                    ? Mono.just(r.correlationMetadata())
                                    : Mono.<Long>error(r.exception()))
                            .collectList()
                            .timeout(Duration.ofSeconds(20))
                            .flatMap(seqs -> outbox.marcarPublicados(seqs, clock.instant())
                                    .doOnSuccess(n -> publicados.increment(seqs.size()))
                                    .thenReturn(seqs.size()));
                });
    }

    private SenderRecord<String, String, Long> aRegistro(MensajeOutbox m) {
        ProducerRecord<String, String> registro =
                new ProducerRecord<>(kafka.topic(), m.aggregateId().toString(), m.payload());
        registro.headers()
                .add("tipo", m.tipo().getBytes(StandardCharsets.UTF_8))
                .add("eventId", m.eventId().toString().getBytes(StandardCharsets.UTF_8))
                .add("schemaVersion", String.valueOf(EventoTriaje.SCHEMA_VERSION).getBytes(StandardCharsets.UTF_8))
                .add("contentType", "application/json".getBytes(StandardCharsets.UTF_8));
        return SenderRecord.create(registro, m.seq());
    }
}
