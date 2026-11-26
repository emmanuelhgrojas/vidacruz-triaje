package co.vidacruz.platform.web;

import java.net.URI;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebInputException;

/**
 * Errores transversales en formato RFC 7807. Cada servicio agrega su propio manejador (con mayor
 * precedencia) para sus excepciones de dominio.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public class ManejadorErroresComunes {

    private static final Logger log = LoggerFactory.getLogger(ManejadorErroresComunes.class);

    @ExceptionHandler(WebExchangeBindException.class)
    public ResponseEntity<ProblemDetail> validacion(WebExchangeBindException ex) {
        List<Map<String, Object>> errores = ex.getFieldErrors().stream()
                .sorted(Comparator.comparing(FieldError::getField))
                .map(fe -> Map.<String, Object>of(
                        "campo", fe.getField(),
                        "mensaje", String.valueOf(fe.getDefaultMessage()),
                        "valorRecibido", String.valueOf(fe.getRejectedValue())))
                .toList();
        List<String> globales = ex.getGlobalErrors().stream().map(e -> String.valueOf(e.getDefaultMessage())).toList();
        String detalle = errores.isEmpty()
                ? String.join("; ", globales)
                : errores.stream().map(e -> e.get("campo") + ": " + e.get("mensaje"))
                        .reduce((a, b) -> a + "; " + b).orElse("");
        ProblemDetail problema = problema(HttpStatus.BAD_REQUEST, "Datos de entrada invalidos", detalle);
        problema.setProperty("errores", errores);
        return ResponseEntity.badRequest().body(problema);
    }

    @ExceptionHandler(ServerWebInputException.class)
    public ResponseEntity<ProblemDetail> entradaInvalida(ServerWebInputException ex) {
        String causa = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : ex.getReason();
        return ResponseEntity.badRequest().body(problema(HttpStatus.BAD_REQUEST, "Solicitud mal formada",
                ex.getReason() + (causa != null ? " (" + recortar(causa) + ")" : "")));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> estado(ResponseStatusException ex) {
        HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(ex.getStatusCode(), ex.getReason());
        problema.setTitle(status != null ? status.getReasonPhrase() : "Error");
        return ResponseEntity.status(ex.getStatusCode()).body(problema);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> inesperado(Exception ex) {
        log.error("Error no controlado", ex);
        return ResponseEntity.internalServerError().body(problema(HttpStatus.INTERNAL_SERVER_ERROR,
                "Error interno", "Ocurrio un error inesperado. Use el X-Correlation-Id para rastrearlo."));
    }

    public static ProblemDetail problema(HttpStatus status, String titulo, String detalle) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(status, detalle);
        problema.setTitle(titulo);
        problema.setType(URI.create("about:blank"));
        return problema;
    }

    private static String recortar(String texto) {
        return texto.length() > 200 ? texto.substring(0, 200) + "..." : texto;
    }
}
