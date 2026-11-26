package co.vidacruz.triage.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

/** Fila del reporte de operacion (RF-05). Las esperas son null si en esa hora nadie entro a consulta. */
public record FilaReporteHora(
        Instant hora,
        long totalRegistrados,
        Map<String, Long> porNivel,
        long atendidos,
        BigDecimal esperaPromedioMinutos,
        BigDecimal esperaP95Minutos) {
}
