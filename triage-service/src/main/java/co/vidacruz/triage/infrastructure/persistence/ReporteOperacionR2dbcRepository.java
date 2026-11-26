package co.vidacruz.triage.infrastructure.persistence;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.core.io.ClassPathResource;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.util.StreamUtils;

import co.vidacruz.triage.application.FilaReporteHora;
import co.vidacruz.triage.application.port.ReporteOperacionRepository;
import co.vidacruz.triage.domain.NivelTriaje;
import reactor.core.publisher.Flux;

@Repository
class ReporteOperacionR2dbcRepository implements ReporteOperacionRepository {

    private final DatabaseClient db;
    private final String sql;

    ReporteOperacionR2dbcRepository(DatabaseClient db) {
        this.db = db;
        // Se carga una sola vez al arrancar (no en el event loop)
        try {
            this.sql = StreamUtils.copyToString(new ClassPathResource("sql/reporte_operacion.sql").getInputStream(),
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo cargar sql/reporte_operacion.sql", e);
        }
    }

    @Override
    public Flux<FilaReporteHora> reportePorHora(Instant desde, Instant hasta) {
        return db.sql(sql)
                .bind("desde", PacienteR2dbcRepository.aOffset(desde))
                .bind("hasta", PacienteR2dbcRepository.aOffset(hasta))
                .map(r -> {
                    Map<String, Long> porNivel = new LinkedHashMap<>();
                    for (NivelTriaje nivel : NivelTriaje.values()) {
                        porNivel.put(nivel.name(), r.get(nivel.name().toLowerCase(), Long.class));
                    }
                    return new FilaReporteHora(
                            r.get("hora", OffsetDateTime.class).toInstant(),
                            r.get("total", Long.class),
                            porNivel,
                            r.get("atendidos", Long.class),
                            r.get("espera_promedio_min", BigDecimal.class),
                            r.get("espera_p95_min", BigDecimal.class));
                })
                .all();
    }
}
