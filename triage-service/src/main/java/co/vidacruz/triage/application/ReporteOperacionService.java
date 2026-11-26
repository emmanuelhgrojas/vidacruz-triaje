package co.vidacruz.triage.application;

import java.time.Duration;
import java.time.Instant;

import org.springframework.stereotype.Service;

import co.vidacruz.triage.application.port.ReporteOperacionRepository;
import reactor.core.publisher.Flux;

/** RF-05: el calculo se delega por completo a SQL (sin agregar en memoria). */
@Service
public class ReporteOperacionService {

    static final Duration RANGO_MAXIMO = Duration.ofDays(31);

    private final ReporteOperacionRepository repositorio;

    public ReporteOperacionService(ReporteOperacionRepository repositorio) {
        this.repositorio = repositorio;
    }

    public Flux<FilaReporteHora> reporte(Instant desde, Instant hasta) {
        if (!desde.isBefore(hasta)) {
            return Flux.error(new IllegalArgumentException("'desde' debe ser anterior a 'hasta'"));
        }
        if (Duration.between(desde, hasta).compareTo(RANGO_MAXIMO) > 0) {
            return Flux.error(new IllegalArgumentException("El rango maximo del reporte es de 31 dias"));
        }
        return repositorio.reportePorHora(desde, hasta);
    }
}
