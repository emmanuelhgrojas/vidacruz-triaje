package co.vidacruz.triage.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.vidacruz.triage.application.port.AuditoriaRepository;
import co.vidacruz.triage.application.port.OutboxRepository;
import co.vidacruz.triage.application.port.PacienteRepository;
import co.vidacruz.triage.domain.EntradaAuditoria;
import co.vidacruz.triage.domain.EstadoPaciente;
import co.vidacruz.triage.domain.TipoEvento;
import reactor.core.publisher.Mono;

/**
 * RF-03. Un ciclo escala, en una sola transaccion, a todos los pacientes con SLA vencido.
 *
 * <p>La idempotencia (RN-03) la garantiza el UPDATE condicional ({@code escalado = false AND
 * estado = 'REGISTRADO'}): un segundo ciclo, otra replica concurrente o un reintento no encuentran
 * filas, por lo que no se duplica ni la auditoria ni el evento.
 */
@Service
public class EscalamientoService {

    private static final Logger log = LoggerFactory.getLogger(EscalamientoService.class);
    private static final String CORRELACION_SCHEDULER = "escalamiento-automatico";

    private final PacienteRepository pacientes;
    private final AuditoriaRepository auditoria;
    private final OutboxRepository outbox;
    private final TriageMetricas metricas;
    private final TriageProperties propiedades;
    private final Clock clock;

    public EscalamientoService(PacienteRepository pacientes, AuditoriaRepository auditoria, OutboxRepository outbox,
                               TriageMetricas metricas, TriageProperties propiedades, Clock clock) {
        this.pacientes = pacientes;
        this.auditoria = auditoria;
        this.outbox = outbox;
        this.metricas = metricas;
        this.propiedades = propiedades;
        this.clock = clock;
    }

    /** @return cantidad de pacientes escalados en este ciclo. */
    @Transactional
    public Mono<Long> ejecutarCiclo() {
        return Mono.defer(() -> {
            Instant ahora = clock.instant();
            return pacientes.escalarVencidos(ahora, propiedades.escalamiento().lote())
                    .concatMap(p -> {
                        long esperaMin = Duration.between(p.fechaRegistro(), ahora).toMinutes();
                        String detalle = "escalado=true; nivel=" + p.nivel() + "; slaMinutos=" + p.slaMinutos()
                                + "; esperaMinutos=" + esperaMin;
                        return auditoria.registrar(EntradaAuditoria.nueva(p.id(), ahora, EstadoPaciente.REGISTRADO,
                                        EstadoPaciente.REGISTRADO, TipoEvento.PACIENTE_ESCALADO, detalle,
                                        CORRELACION_SCHEDULER))
                                .then(outbox.guardar(EventoTriaje.de(TipoEvento.PACIENTE_ESCALADO, p,
                                        EstadoPaciente.REGISTRADO, ahora, CORRELACION_SCHEDULER)))
                                .doOnSuccess(v -> {
                                    metricas.escalado(p.nivel());
                                    log.warn("Paciente ESCALADO id={} nivel={} slaMinutos={} esperaMinutos={}",
                                            p.id(), p.nivel(), p.slaMinutos(), esperaMin);
                                })
                                .thenReturn(p);
                    })
                    .count();
        });
    }
}
