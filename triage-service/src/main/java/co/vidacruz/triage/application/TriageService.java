package co.vidacruz.triage.application;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.vidacruz.platform.web.CorrelationIdWebFilter;
import co.vidacruz.triage.application.port.AuditoriaRepository;
import co.vidacruz.triage.application.port.OutboxRepository;
import co.vidacruz.triage.application.port.PacienteRepository;
import co.vidacruz.triage.domain.ClasificadorTriaje;
import co.vidacruz.triage.domain.EntradaAuditoria;
import co.vidacruz.triage.domain.EstadoPaciente;
import co.vidacruz.triage.domain.ModificacionConcurrenteException;
import co.vidacruz.triage.domain.NivelTriaje;
import co.vidacruz.triage.domain.Paciente;
import co.vidacruz.triage.domain.PacienteNoEncontradoException;
import co.vidacruz.triage.domain.TipoEvento;
import co.vidacruz.triage.domain.TransicionInvalidaException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Casos de uso RF-01 y RF-02. Cada operacion es una transaccion: estado + auditoria + outbox. */
@Service
public class TriageService {

    private static final Logger log = LoggerFactory.getLogger(TriageService.class);

    private final PacienteRepository pacientes;
    private final AuditoriaRepository auditoria;
    private final OutboxRepository outbox;
    private final ClasificadorTriaje clasificador;
    private final TriageProperties propiedades;
    private final TriageMetricas metricas;
    private final Clock clock;

    public TriageService(PacienteRepository pacientes, AuditoriaRepository auditoria, OutboxRepository outbox,
                         ClasificadorTriaje clasificador, TriageProperties propiedades, TriageMetricas metricas,
                         Clock clock) {
        this.pacientes = pacientes;
        this.auditoria = auditoria;
        this.outbox = outbox;
        this.clasificador = clasificador;
        this.propiedades = propiedades;
        this.metricas = metricas;
        this.clock = clock;
    }

    @Transactional
    public Mono<Paciente> registrar(NuevoPaciente cmd) {
        return Mono.deferContextual(ctx -> {
            String correlationId = CorrelationIdWebFilter.desde(ctx);
            Instant ahora = clock.instant();
            NivelTriaje nivel = clasificador.clasificar(cmd.signos(), cmd.quejaPrincipal());
            Paciente nuevo = Paciente.registrar(UUID.randomUUID(), cmd.nombreCompleto().trim(), cmd.edad(),
                    cmd.signos(), cmd.quejaPrincipal().trim(), nivel, propiedades.slaPara(nivel), ahora);
            return pacientes.guardarNuevo(nuevo)
                    .flatMap(p -> auditoria.registrar(EntradaAuditoria.nueva(p.id(), ahora, null,
                                    EstadoPaciente.REGISTRADO, TipoEvento.PACIENTE_REGISTRADO,
                                    "nivel=" + nivel + "; slaMinutos=" + p.slaMinutos(), correlationId))
                            .then(outbox.guardar(EventoTriaje.de(TipoEvento.PACIENTE_REGISTRADO, p, null, ahora,
                                    correlationId)))
                            .thenReturn(p));
        }).doOnSuccess(p -> {
            metricas.clasificado(p.nivel());
            log.info("Paciente registrado id={} nivel={} slaMinutos={}", p.id(), p.nivel(), p.slaMinutos());
        });
    }

    @Transactional
    public Mono<Paciente> cambiarEstado(UUID id, EstadoPaciente destino) {
        return Mono.deferContextual(ctx -> pacientes.buscarPorId(id)
                .switchIfEmpty(Mono.error(() -> new PacienteNoEncontradoException(id)))
                .flatMap(actual -> {
                    if (!actual.estado().puedeTransicionarA(destino)) {
                        return Mono.error(new TransicionInvalidaException(actual.estado(), destino));
                    }
                    Instant ahora = clock.instant();
                    String correlationId = CorrelationIdWebFilter.desde(ctx);
                    TipoEvento tipo = TipoEvento.paraTransicionHacia(destino);
                    return pacientes.actualizarEstado(id, actual.estado(), destino, ahora)
                            .switchIfEmpty(Mono.error(() -> new ModificacionConcurrenteException(id)))
                            .flatMap(p -> auditoria.registrar(EntradaAuditoria.nueva(id, ahora, actual.estado(),
                                            destino, tipo, null, correlationId))
                                    .then(outbox.guardar(EventoTriaje.de(tipo, p, actual.estado(), ahora,
                                            correlationId)))
                                    .doOnSuccess(v -> metricas.transicion(actual.estado(), destino))
                                    .thenReturn(p));
                }));
    }

    public Mono<Paciente> obtener(UUID id) {
        return pacientes.buscarPorId(id).switchIfEmpty(Mono.error(() -> new PacienteNoEncontradoException(id)));
    }

    public Flux<EntradaAuditoria> auditoria(UUID id) {
        return obtener(id).thenMany(auditoria.listarPorPaciente(id));
    }

    public Instant ahora() {
        return clock.instant();
    }
}
