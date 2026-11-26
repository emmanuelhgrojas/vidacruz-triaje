package co.vidacruz.asistente.web;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import co.vidacruz.asistente.application.AsistenteNoDisponibleException;
import co.vidacruz.platform.web.ManejadorErroresComunes;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ManejadorErroresAsistente {

    /** Modo degradado explicito: 503 + Retry-After + protocolos relacionados (sin contenido generado). */
    @ExceptionHandler(AsistenteNoDisponibleException.class)
    public ResponseEntity<ProblemDetail> noDisponible(AsistenteNoDisponibleException ex) {
        ProblemDetail problema = ManejadorErroresComunes.problema(HttpStatus.SERVICE_UNAVAILABLE,
                "Asistente clinico en modo degradado", ex.getMessage());
        problema.setProperty("modo", "DEGRADADO");
        problema.setProperty("protocolosRelacionados", ex.protocolosRelacionados());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "30")
                .body(problema);
    }
}
