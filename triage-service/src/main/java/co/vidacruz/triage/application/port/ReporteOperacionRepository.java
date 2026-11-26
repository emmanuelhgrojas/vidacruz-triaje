package co.vidacruz.triage.application.port;

import java.time.Instant;

import co.vidacruz.triage.application.FilaReporteHora;
import reactor.core.publisher.Flux;

public interface ReporteOperacionRepository {

    Flux<FilaReporteHora> reportePorHora(Instant desde, Instant hasta);
}
