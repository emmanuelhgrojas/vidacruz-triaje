package co.vidacruz.alertas.infrastructure;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import co.vidacruz.alertas.application.AlertasProperties;
import co.vidacruz.alertas.domain.AlertaEscalamiento;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.micrometer.core.instrument.MeterRegistry;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

/**
 * Canal push hacia el chat del equipo medico (Microsoft Teams via Workflows/Adaptive Card, o Slack).
 * Timeout + reintentos con backoff (solo ante 5xx/red) + circuit breaker. Un fallo aqui NO pierde la
 * alerta: ya quedo en el historial y fue difundida por SSE.
 */
public class NotificadorWebhook {

    private static final Logger log = LoggerFactory.getLogger(NotificadorWebhook.class);

    private final WebClient webClient;
    private final AlertasProperties.Webhook config;
    private final CircuitBreaker circuitBreaker;
    private final MeterRegistry registry;

    public NotificadorWebhook(WebClient webClient, AlertasProperties.Webhook config, CircuitBreaker circuitBreaker,
                              MeterRegistry registry) {
        this.webClient = webClient;
        this.config = config;
        this.circuitBreaker = circuitBreaker;
        this.registry = registry;
    }

    public Mono<Void> notificar(AlertaEscalamiento alerta) {
        if (!config.habilitado()) {
            return Mono.empty();
        }
        return Mono.defer(() -> webClient.post()
                        .uri(config.url())
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(cuerpo(alerta))
                        .retrieve()
                        .toBodilessEntity()
                        .timeout(config.timeout()))
                .retryWhen(Retry.backoff(config.reintentos(), Duration.ofMillis(500))
                        .filter(NotificadorWebhook::esReintentable))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .doOnSuccess(r -> contar("enviada"))
                .onErrorResume(e -> {
                    contar("fallida");
                    log.error("No se pudo notificar la alerta {} por webhook: {}", alerta.id(), e.toString());
                    return Mono.empty();
                })
                .then();
    }

    Object cuerpo(AlertaEscalamiento a) {
        if ("slack".equalsIgnoreCase(config.formato())) {
            return Map.of("text", ":rotating_light: " + a.mensaje() + " <" + a.enlaceDetalle() + "|Ver paciente>");
        }
        // Microsoft Teams (Workflows "post to a channel when a webhook request is received")
        Map<String, Object> tarjeta = Map.of(
                "$schema", "http://adaptivecards.io/schemas/adaptive-card.json",
                "type", "AdaptiveCard",
                "version", "1.4",
                "body", List.of(
                        Map.of("type", "TextBlock", "size", "Large", "weight", "Bolder", "color", "Attention",
                                "text", "Paciente escalado - " + a.nivel()),
                        Map.of("type", "TextBlock", "wrap", true, "text", a.mensaje()),
                        Map.of("type", "FactSet", "facts", List.of(
                                Map.of("title", "Nivel", "value", a.nivel()),
                                Map.of("title", "SLA", "value", a.slaMinutos() + " min"),
                                Map.of("title", "Espera", "value", a.minutosEspera() + " min"),
                                Map.of("title", "Paciente", "value", a.pacienteId().toString())))),
                "actions", List.of(Map.of("type", "Action.OpenUrl", "title", "Ver paciente",
                        "url", a.enlaceDetalle())));
        return Map.of("type", "message", "attachments", List.of(Map.of(
                "contentType", "application/vnd.microsoft.card.adaptive", "content", tarjeta)));
    }

    static boolean esReintentable(Throwable e) {
        if (e instanceof WebClientResponseException w) {
            return w.getStatusCode().is5xxServerError() || w.getStatusCode().value() == 429;
        }
        return true; // errores de red / timeout
    }

    private void contar(String resultado) {
        registry.counter("alertas.webhook", "resultado", resultado).increment();
    }
}
