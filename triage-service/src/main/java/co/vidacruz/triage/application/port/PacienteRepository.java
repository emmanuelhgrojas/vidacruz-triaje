package co.vidacruz.triage.application.port;

import java.time.Instant;
import java.util.UUID;

import co.vidacruz.triage.domain.EstadoPaciente;
import co.vidacruz.triage.domain.Paciente;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface PacienteRepository {

    Mono<Paciente> guardarNuevo(Paciente paciente);

    Mono<Paciente> buscarPorId(UUID id);

    /**
     * Cambia el estado solo si el estado actual sigue siendo {@code esperado} (control optimista).
     * @return el paciente actualizado, o vacio si otro proceso lo cambio antes.
     */
    Mono<Paciente> actualizarEstado(UUID id, EstadoPaciente esperado, EstadoPaciente nuevo, Instant ahora);

    /**
     * Marca como escalados, de forma atomica e idempotente, los pacientes REGISTRADOS no escalados
     * cuyo SLA vencio. Solo devuelve las filas que cambiaron en esta llamada (RN-03).
     */
    Flux<Paciente> escalarVencidos(Instant ahora, int lote);
}
