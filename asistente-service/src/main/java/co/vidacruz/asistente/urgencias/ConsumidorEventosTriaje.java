package co.vidacruz.asistente.urgencias;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;

import co.vidacruz.asistente.config.AsistenteProperties;
import co.vidacruz.platform.kafka.KafkaClientProperties;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.kafka.receiver.KafkaReceiver;
import reactor.kafka.receiver.ReceiverOptions;
import reactor.kafka.receiver.ReceiverRecord;
import reactor.util.retry.Retry;

/**
 * Reconstruye el estado de urgencias consumiendo {@code triaje.eventos} (sin llamar al API de triage).
 *
 * <p>Semantica at-least-once: el offset se confirma solo despues de aplicar en Redis. concatMap
 * procesa en orden y propaga backpressure al poll de Kafka. Si Redis falla, el flujo se reinicia con
 * backoff exponencial y retoma desde el ultimo offset confirmado (la proyeccion es idempotente).
 */
@Component
@ConditionalOnProperty(prefix = "asistente.urgencias", name = "consumidor-habilitado", havingValue = "true",
        matchIfMissing = true)
public class ConsumidorEventosTriaje {

    private static final Logger log = LoggerFactory.getLogger(ConsumidorEventosTriaje.class);

    private final KafkaClientProperties kafka;
    private final AsistenteProperties propiedades;
    private final VistaUrgenciasRedis vista;
    private final ObjectReader lector;
    private final MeterRegistry registry;
    private Disposable suscripcion;

    public ConsumidorEventosTriaje(KafkaClientProperties kafka, AsistenteProperties propiedades,
                                   VistaUrgenciasRedis vista, ObjectMapper mapper, MeterRegistry registry) {
        this.kafka = kafka;
        this.propiedades = propiedades;
        this.vista = vista;
        this.lector = mapper.readerFor(EventoTriaje.class).without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        this.registry = registry;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void iniciar() {
        Map<String, Object> cfg = kafka.configuracionComun();
        cfg.put(ConsumerConfig.GROUP_ID_CONFIG, propiedades.urgencias().grupoConsumidor());
        cfg.put(ConsumerConfig.CLIENT_ID_CONFIG, "asistente-service");
        cfg.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        cfg.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        cfg.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        cfg.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        ReceiverOptions<String, String> opciones = ReceiverOptions.<String, String>create(cfg)
                .subscription(List.of(kafka.topic()))
                .commitInterval(Duration.ofSeconds(1));

        suscripcion = Flux.defer(() -> KafkaReceiver.create(opciones).receive())
                .concatMap(registro -> procesar(registro)
                        .then(Mono.fromRunnable(() -> registro.receiverOffset().acknowledge())))
                .retryWhen(Retry.backoff(Long.MAX_VALUE, Duration.ofSeconds(1))
                        .maxBackoff(Duration.ofSeconds(30))
                        .doBeforeRetry(s -> log.warn("Consumidor de triaje.eventos reiniciando (intento {}): {}",
                                s.totalRetries() + 1, s.failure().toString())))
                .subscribe();
        log.info("Consumidor de {} iniciado (grupo {})", kafka.topic(), propiedades.urgencias().grupoConsumidor());
    }

    Mono<Void> procesar(ReceiverRecord<String, String> registro) {
        EventoTriaje evento;
        try {
            evento = lector.readValue(registro.value());
        } catch (Exception e) {
            // Mensaje envenenado: se registra y se descarta para no bloquear la particion
            log.error("Evento ilegible descartado offset={} particion={}: {}", registro.offset(),
                    registro.partition(), e.getMessage());
            contar("descartado");
            return Mono.empty();
        }
        if (!evento.esValido()) {
            log.error("Evento incompleto descartado offset={}: {}", registro.offset(), registro.value());
            contar("descartado");
            return Mono.empty();
        }
        return vista.aplicar(evento)
                .doOnNext(aplicado -> {
                    try (var ignorado = MDC.putCloseable("correlationId",
                            java.util.Objects.toString(evento.correlationId(), "sin-correlacion"))) {
                        log.debug("Evento {} v{} paciente {} -> {}", evento.tipo(), evento.version(),
                                evento.pacienteId(), aplicado ? "aplicado" : "duplicado/obsoleto");
                    }
                    contar(aplicado ? "aplicado" : "duplicado");
                })
                .then();
    }

    private void contar(String resultado) {
        registry.counter("asistente.eventos.procesados", "resultado", resultado).increment();
    }

    @PreDestroy
    public void detener() {
        if (suscripcion != null) {
            suscripcion.dispose();
        }
    }
}
