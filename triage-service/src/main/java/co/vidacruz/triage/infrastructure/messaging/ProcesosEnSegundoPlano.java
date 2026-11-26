package co.vidacruz.triage.infrastructure.messaging;

import java.time.Duration;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import co.vidacruz.triage.application.EscalamientoService;
import co.vidacruz.triage.application.TriageProperties;
import jakarta.annotation.PreDestroy;
import reactor.core.Disposable;
import reactor.core.Disposables;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Bucles reactivos periodicos: relay del outbox y monitor de SLA (RF-03).
 *
 * <p>{@code Flux.interval} + {@code onBackpressureDrop} + {@code concatMap(..., 1)}: si un ciclo
 * tarda mas que el intervalo, los ticks intermedios se descartan en vez de acumularse (backpressure
 * explicita, sin solapamiento de ciclos en la misma replica). Entre replicas, la coordinacion la da
 * {@code FOR UPDATE SKIP LOCKED} en la base de datos.
 */
@Component
public class ProcesosEnSegundoPlano {

    private static final Logger log = LoggerFactory.getLogger(ProcesosEnSegundoPlano.class);

    private final OutboxPublicador outbox;
    private final EscalamientoService escalamiento;
    private final TriageProperties propiedades;
    private final Disposable.Composite suscripciones = Disposables.composite();

    public ProcesosEnSegundoPlano(OutboxPublicador outbox, EscalamientoService escalamiento,
                                  TriageProperties propiedades) {
        this.outbox = outbox;
        this.escalamiento = escalamiento;
        this.propiedades = propiedades;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void iniciar() {
        if (propiedades.outbox().habilitado()) {
            int lote = propiedades.outbox().lote();
            suscripciones.add(periodico("outbox-relay", propiedades.outbox().intervalo(),
                    // Drena mientras haya lotes completos
                    () -> outbox.publicarLote()
                            .expand(n -> n >= lote ? outbox.publicarLote() : Mono.empty())
                            .reduce(0, Integer::sum)));
        }
        if (propiedades.escalamiento().habilitado()) {
            suscripciones.add(periodico("monitor-sla", propiedades.escalamiento().intervalo(),
                    escalamiento::ejecutarCiclo));
        }
        log.info("Procesos en segundo plano iniciados: outbox={} ({}), escalamiento={} ({})",
                propiedades.outbox().habilitado(), propiedades.outbox().intervalo(),
                propiedades.escalamiento().habilitado(), propiedades.escalamiento().intervalo());
    }

    private Disposable periodico(String nombre, Duration intervalo, Supplier<Mono<? extends Number>> ciclo) {
        return Flux.interval(intervalo, intervalo)
                .onBackpressureDrop(tick -> log.debug("{}: ciclo anterior en curso, tick {} omitido", nombre, tick))
                .concatMap(tick -> Mono.defer(ciclo::get)
                        .doOnNext(n -> {
                            if (n.longValue() > 0) {
                                log.info("{}: {} elementos procesados", nombre, n);
                            }
                        })
                        .onErrorResume(e -> {
                            log.warn("{}: el ciclo fallo, se reintentara en el siguiente intervalo: {}", nombre,
                                    e.toString());
                            return Mono.empty();
                        }), 1)
                .subscribe();
    }

    @PreDestroy
    public void detener() {
        suscripciones.dispose();
    }
}
