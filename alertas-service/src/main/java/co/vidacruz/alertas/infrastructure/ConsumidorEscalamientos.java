package co.vidacruz.alertas.infrastructure;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;

import co.vidacruz.alertas.application.AlertasProperties;
import co.vidacruz.alertas.application.DifusorAlertas;
import co.vidacruz.alertas.application.ProcesadorAlertas;
import co.vidacruz.alertas.domain.EventoEscalamiento;
import co.vidacruz.platform.kafka.KafkaClientProperties;
import jakarta.annotation.PreDestroy;
import reactor.core.Disposable;
import reactor.core.Disposables;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.kafka.receiver.KafkaReceiver;
import reactor.kafka.receiver.ReceiverOptions;
import reactor.util.retry.Retry;

/**
 * Dos flujos reactivos:
 * <ul>
 *   <li>Kafka (grupo compartido): cada paciente_escalado se procesa una vez en todo el cluster.</li>
 *   <li>Redis Pub/Sub -> difusor SSE local: todas las replicas reciben la alerta para sus clientes.</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(prefix = "alertas", name = "consumidores-habilitados", havingValue = "true",
        matchIfMissing = true)
public class ConsumidorEscalamientos {

    private static final Logger log = LoggerFactory.getLogger(ConsumidorEscalamientos.class);

    private final KafkaClientProperties kafka;
    private final AlertasProperties propiedades;
    private final ProcesadorAlertas procesador;
    private final HistorialAlertasRedis historial;
    private final DifusorAlertas difusor;
    private final ObjectReader lector;
    private final Disposable.Composite suscripciones = Disposables.composite();

    public ConsumidorEscalamientos(KafkaClientProperties kafka, AlertasProperties propiedades,
                                   ProcesadorAlertas procesador, HistorialAlertasRedis historial,
                                   DifusorAlertas difusor, ObjectMapper mapper) {
        this.kafka = kafka;
        this.propiedades = propiedades;
        this.procesador = procesador;
        this.historial = historial;
        this.difusor = difusor;
        this.lector = mapper.readerFor(EventoEscalamiento.class)
                .without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void iniciar() {
        Map<String, Object> cfg = kafka.configuracionComun();
        cfg.put(ConsumerConfig.GROUP_ID_CONFIG, propiedades.grupoNotificador());
        cfg.put(ConsumerConfig.CLIENT_ID_CONFIG, "alertas-service");
        cfg.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        cfg.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        cfg.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        cfg.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        ReceiverOptions<String, String> opciones = ReceiverOptions.<String, String>create(cfg)
                .subscription(List.of(kafka.topic()))
                .commitInterval(Duration.ofSeconds(1));

        suscripciones.add(Flux.defer(() -> KafkaReceiver.create(opciones).receive())
                .concatMap(registro -> leer(registro.value())
                        .flatMap(procesador::procesar)
                        .then(Mono.fromRunnable(() -> registro.receiverOffset().acknowledge())))
                .retryWhen(reintentoInfinito("kafka"))
                .subscribe());

        suscripciones.add(Flux.defer(historial::escucharDifusion)
                .doOnNext(difusor::publicar)
                .retryWhen(reintentoInfinito("redis-pubsub"))
                .subscribe());
        log.info("Consumidores de alertas iniciados (grupo {})", propiedades.grupoNotificador());
    }

    private Mono<EventoEscalamiento> leer(String json) {
        try {
            EventoEscalamiento evento = lector.readValue(json);
            return evento.esEscalamiento() ? Mono.just(evento) : Mono.empty();
        } catch (Exception e) {
            log.error("Evento ilegible descartado: {}", e.getMessage());
            return Mono.empty();
        }
    }

    private static Retry reintentoInfinito(String origen) {
        return Retry.backoff(Long.MAX_VALUE, Duration.ofSeconds(1))
                .maxBackoff(Duration.ofSeconds(30))
                .doBeforeRetry(s -> log.warn("Flujo {} reiniciando: {}", origen, s.failure().toString()));
    }

    @PreDestroy
    public void detener() {
        suscripciones.dispose();
    }
}
