package co.vidacruz.alertas.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;

import co.vidacruz.alertas.application.AlertasProperties;
import co.vidacruz.alertas.domain.AlertaEscalamiento;
import co.vidacruz.alertas.domain.EventoEscalamiento;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class NotificadorWebhookTest {

    static final AlertaEscalamiento ALERTA = AlertaEscalamiento.desde(new EventoEscalamiento(UUID.randomUUID(),
            "paciente_escalado", UUID.randomUUID(), "CRITICO", 1, 5, Instant.parse("2030-01-01T10:07:00Z"),
            Instant.parse("2030-01-01T10:00:00Z"), "c-1"), "https://triage.vidacruz.co/");

    @Test
    @DisplayName("La alerta calcula la espera y no expone datos personales")
    void construyeAlerta() {
        assertThat(ALERTA.minutosEspera()).isEqualTo(7);
        assertThat(ALERTA.mensaje()).contains("CRITICO").contains("7 min").contains("SLA 5 min");
        assertThat(ALERTA.enlaceDetalle()).isEqualTo("https://triage.vidacruz.co/triage/pacientes/" + ALERTA.pacienteId());
    }

    @Test
    @DisplayName("Reintenta ante 5xx y termina enviando")
    void reintentaYEnvia() {
        AtomicInteger llamadas = new AtomicInteger();
        WebClient cliente = WebClient.builder().exchangeFunction(req -> Mono.just(
                llamadas.incrementAndGet() < 3
                        ? ClientResponse.create(HttpStatus.BAD_GATEWAY).build()
                        : ClientResponse.create(HttpStatus.OK).build())).build();
        var registro = new SimpleMeterRegistry();
        var notificador = new NotificadorWebhook(cliente, webhook("teams"), CircuitBreaker.ofDefaults("t"), registro);

        StepVerifier.create(notificador.notificar(ALERTA)).verifyComplete();
        assertThat(llamadas).hasValue(3);
        assertThat(registro.counter("alertas.webhook", "resultado", "enviada").count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("Un 4xx no se reintenta y el fallo no rompe el flujo")
    void noReintentaErroresDeCliente() {
        AtomicInteger llamadas = new AtomicInteger();
        WebClient cliente = WebClient.builder().exchangeFunction(req -> {
            llamadas.incrementAndGet();
            return Mono.just(ClientResponse.create(HttpStatus.BAD_REQUEST).build());
        }).build();
        var registro = new SimpleMeterRegistry();
        var notificador = new NotificadorWebhook(cliente, webhook("slack"), CircuitBreaker.ofDefaults("t"), registro);

        StepVerifier.create(notificador.notificar(ALERTA)).verifyComplete();
        assertThat(llamadas).hasValue(1);
        assertThat(registro.counter("alertas.webhook", "resultado", "fallida").count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("Sin URL configurada el canal queda deshabilitado")
    void deshabilitado() {
        WebClient cliente = WebClient.builder().exchangeFunction(req -> {
            throw new AssertionError("no debe llamarse");
        }).build();
        var notificador = new NotificadorWebhook(cliente,
                new AlertasProperties.Webhook("", "teams", Duration.ofSeconds(1), 3),
                CircuitBreaker.ofDefaults("t"), new SimpleMeterRegistry());
        StepVerifier.create(notificador.notificar(ALERTA)).verifyComplete();
    }

    private static AlertasProperties.Webhook webhook(String formato) {
        return new AlertasProperties.Webhook("https://hooks.example.test/x", formato, Duration.ofSeconds(1), 3);
    }
}
