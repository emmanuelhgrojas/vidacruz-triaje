package co.vidacruz.triage.infrastructure.web;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import co.vidacruz.platform.web.ManejadorErroresComunes;
import co.vidacruz.triage.domain.ModificacionConcurrenteException;
import co.vidacruz.triage.domain.PacienteNoEncontradoException;
import co.vidacruz.triage.domain.TransicionInvalidaException;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ManejadorErroresTriage {

    @ExceptionHandler(PacienteNoEncontradoException.class)
    public ResponseEntity<ProblemDetail> noEncontrado(PacienteNoEncontradoException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ManejadorErroresComunes.problema(HttpStatus.NOT_FOUND, "Paciente no encontrado", ex.getMessage()));
    }

    @ExceptionHandler(TransicionInvalidaException.class)
    public ResponseEntity<ProblemDetail> transicionInvalida(TransicionInvalidaException ex) {
        ProblemDetail problema = ManejadorErroresComunes.problema(HttpStatus.CONFLICT, "Transicion de estado invalida",
                ex.getMessage());
        problema.setProperty("estadoActual", ex.desde().name());
        problema.setProperty("estadoSolicitado", ex.hacia().name());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problema);
    }

    @ExceptionHandler(ModificacionConcurrenteException.class)
    public ResponseEntity<ProblemDetail> concurrencia(ModificacionConcurrenteException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ManejadorErroresComunes.problema(HttpStatus.CONFLICT, "Conflicto de concurrencia",
                        ex.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> argumentoInvalido(IllegalArgumentException ex) {
        return ResponseEntity.badRequest()
                .body(ManejadorErroresComunes.problema(HttpStatus.BAD_REQUEST, "Parametros invalidos", ex.getMessage()));
    }
}
