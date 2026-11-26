package co.vidacruz.triage.domain;

import java.util.UUID;

/** El estado cambio entre la lectura y la escritura (otra peticion lo modifico primero). */
public class ModificacionConcurrenteException extends RuntimeException {
    public ModificacionConcurrenteException(UUID id) {
        super("El paciente " + id + " fue modificado por otra operacion. Consulte su estado y reintente.");
    }
}
