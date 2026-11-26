package co.vidacruz.triage.application.port;

import java.util.UUID;

import co.vidacruz.triage.domain.EntradaAuditoria;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Solo insercion y lectura: la auditoria no se modifica ni se borra (RN-04). */
public interface AuditoriaRepository {

    Mono<Void> registrar(EntradaAuditoria entrada);

    Flux<EntradaAuditoria> listarPorPaciente(UUID pacienteId);
}
