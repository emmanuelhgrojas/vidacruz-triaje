package co.vidacruz.triage.application.port;

import co.vidacruz.triage.application.EventoTriaje;
import reactor.core.publisher.Mono;

/** Transactional outbox: el evento se guarda en la misma transaccion que el cambio de estado. */
public interface OutboxRepository {

    Mono<Void> guardar(EventoTriaje evento);
}
