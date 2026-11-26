package co.vidacruz.alertas.application;

import org.springframework.stereotype.Component;

import co.vidacruz.alertas.domain.AlertaEscalamiento;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * Difusion en memoria a los clientes SSE conectados a esta replica. directBestEffort: un cliente lento
 * no frena a los demas ni al consumidor de Kafka (se le descartan elementos en vez de acumular memoria).
 */
@Component
public class DifusorAlertas {

    private final Sinks.Many<AlertaEscalamiento> sink = Sinks.many().multicast().directBestEffort();

    public void publicar(AlertaEscalamiento alerta) {
        sink.emitNext(alerta, Sinks.EmitFailureHandler.busyLooping(java.time.Duration.ofMillis(100)));
    }

    public Flux<AlertaEscalamiento> flujo() {
        return sink.asFlux();
    }
}
