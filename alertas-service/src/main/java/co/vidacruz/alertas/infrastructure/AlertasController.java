package co.vidacruz.alertas.infrastructure;

import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import co.vidacruz.alertas.application.AlertasProperties;
import co.vidacruz.alertas.application.DifusorAlertas;
import co.vidacruz.alertas.domain.AlertaEscalamiento;
import reactor.core.publisher.Flux;

@RestController
@RequestMapping("/alertas")
public class AlertasController {

    private final HistorialAlertasRedis historial;
    private final DifusorAlertas difusor;
    private final AlertasProperties propiedades;

    public AlertasController(HistorialAlertasRedis historial, DifusorAlertas difusor, AlertasProperties propiedades) {
        this.historial = historial;
        this.difusor = difusor;
        this.propiedades = propiedades;
    }

    /** Historial reciente (la alerta mas nueva primero). */
    @GetMapping
    public Flux<AlertaEscalamiento> recientes(@RequestParam(defaultValue = "50") int limite) {
        return historial.recientes(Math.max(1, Math.min(limite, propiedades.historialMaximo())));
    }

    /**
     * Stream en tiempo real (Server-Sent Events) para pantallas de estacion de enfermeria / tableros.
     * Incluye un comentario keep-alive periodico para atravesar proxies e ingress.
     */
    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<AlertaEscalamiento>> stream() {
        Flux<ServerSentEvent<AlertaEscalamiento>> alertas = difusor.flujo()
                .map(a -> ServerSentEvent.builder(a).id(a.id().toString()).event("paciente_escalado").build());
        Flux<ServerSentEvent<AlertaEscalamiento>> latidos = Flux.interval(propiedades.heartbeatSse())
                .map(i -> ServerSentEvent.<AlertaEscalamiento>builder().comment("keep-alive").build());
        return Flux.merge(alertas, latidos);
    }
}
