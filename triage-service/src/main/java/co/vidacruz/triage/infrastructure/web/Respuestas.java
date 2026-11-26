package co.vidacruz.triage.infrastructure.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import co.vidacruz.triage.application.FilaReporteHora;
import co.vidacruz.triage.domain.EntradaAuditoria;
import co.vidacruz.triage.domain.Paciente;
import co.vidacruz.triage.domain.SignosVitales;

/** DTOs de salida del API de triage. */
public final class Respuestas {

    private Respuestas() {
    }

    public record RegistroPacienteResponse(UUID id, String nivel, int prioridad, int slaMinutos, String estado,
                                           Instant fechaRegistro) {
        static RegistroPacienteResponse de(Paciente p) {
            return new RegistroPacienteResponse(p.id(), p.nivel().name(), p.nivel().prioridad(), p.slaMinutos(),
                    p.estado().name(), p.fechaRegistro());
        }
    }

    public record Flags(boolean escalado, Instant fechaEscalado, boolean slaVencido) {
    }

    public record PacienteDetalleResponse(
            UUID id,
            String nombreCompleto,
            int edad,
            SignosVitales signosVitales,
            String quejaPrincipal,
            String nivel,
            int prioridad,
            int slaMinutos,
            Instant venceSla,
            String estado,
            Instant fechaRegistro,
            Instant fechaEstadoActual,
            String tiempoEnEstadoActual,
            long tiempoEnEstadoActualSegundos,
            Flags flags,
            long version) {

        static PacienteDetalleResponse de(Paciente p, Instant ahora) {
            var enEstado = p.tiempoEnEstadoActual(ahora);
            return new PacienteDetalleResponse(p.id(), p.nombreCompleto(), p.edad(), p.signos(), p.quejaPrincipal(),
                    p.nivel().name(), p.nivel().prioridad(), p.slaMinutos(), p.venceSla(), p.estado().name(),
                    p.fechaRegistro(), p.fechaEstado(), enEstado.withNanos(0).toString(), enEstado.toSeconds(),
                    new Flags(p.escalado(), p.fechaEscalado(), p.slaVencido(ahora)), p.version());
        }
    }

    public record AuditoriaResponse(long id, Instant ocurridoEn, String estadoAnterior, String estadoNuevo,
                                    String tipoEvento, String detalle, String correlationId) {
        static AuditoriaResponse de(EntradaAuditoria e) {
            return new AuditoriaResponse(e.id(), e.ocurridoEn(),
                    e.estadoAnterior() != null ? e.estadoAnterior().name() : null, e.estadoNuevo().name(),
                    e.tipoEvento().codigo(), e.detalle(), e.correlationId());
        }
    }

    public record FilaReporteResponse(Instant hora, long totalRegistrados, Map<String, Long> porNivel,
                                      long atendidos, BigDecimal esperaPromedioMinutos, BigDecimal esperaP95Minutos) {
        static FilaReporteResponse de(FilaReporteHora f) {
            return new FilaReporteResponse(f.hora(), f.totalRegistrados(), f.porNivel(), f.atendidos(),
                    f.esperaPromedioMinutos(), f.esperaP95Minutos());
        }
    }

    public record ReporteOperacionResponse(Instant desde, Instant hasta, String zonaHoraria, String metodoP95,
                                           List<FilaReporteResponse> horas) {
    }
}
