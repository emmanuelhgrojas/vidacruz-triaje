package co.vidacruz.alertas.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import co.vidacruz.alertas.domain.AlertaEscalamiento;
import co.vidacruz.alertas.domain.EventoEscalamiento;
import co.vidacruz.alertas.infrastructure.HistorialAlertasRedis;
import co.vidacruz.alertas.infrastructure.NotificadorWebhook;
import io.micrometer.core.instrument.MeterRegistry;
import reactor.core.publisher.Mono;

/** Caso de uso del grupo de consumo compartido: registrar una sola vez y notificar por webhook. */
@Component
public class ProcesadorAlertas {

    private static final Logger log = LoggerFactory.getLogger(ProcesadorAlertas.class);

    private final HistorialAlertasRedis historial;
    private final NotificadorWebhook webhook;
    private final AlertasProperties propiedades;
    private final MeterRegistry registry;

    public ProcesadorAlertas(HistorialAlertasRedis historial, NotificadorWebhook webhook,
                             AlertasProperties propiedades, MeterRegistry registry) {
        this.historial = historial;
        this.webhook = webhook;
        this.propiedades = propiedades;
        this.registry = registry;
    }

    public Mono<Void> procesar(EventoEscalamiento evento) {
        AlertaEscalamiento alerta = AlertaEscalamiento.desde(evento, propiedades.triageUrlPublica());
        return historial.registrarSiEsNueva(alerta)
                .flatMap(nueva -> {
                    if (!nueva) {
                        log.debug("Alerta {} ya procesada (reentrega)", alerta.id());
                        return Mono.empty();
                    }
                    registry.counter("alertas.generadas", "nivel", alerta.nivel()).increment();
                    log.warn("ALERTA: {} paciente={}", alerta.mensaje(), alerta.pacienteId());
                    // Difusion a todas las replicas (SSE) y, en paralelo, push al chat del equipo medico
                    return Mono.when(historial.difundir(alerta), webhook.notificar(alerta));
                });
    }
}
