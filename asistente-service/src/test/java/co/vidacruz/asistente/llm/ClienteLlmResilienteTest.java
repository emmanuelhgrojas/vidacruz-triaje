package co.vidacruz.asistente.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class ClienteLlmResilienteTest {

    private static CircuitBreaker circuitBreaker() {
        return CircuitBreaker.of("llm-test", CircuitBreakerConfig.custom()
                .slidingWindowSize(4)
                .minimumNumberOfCalls(4)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofMinutes(5))
                .build());
    }

    @Test
    @DisplayName("Tras fallas repetidas el circuito se abre y deja de invocar al proveedor")
    void abreElCircuito() {
        AtomicInteger invocaciones = new AtomicInteger();
        LlmClient fallando = (s, u) -> Mono.defer(() -> {
            invocaciones.incrementAndGet();
            return Mono.error(new IllegalStateException("HTTP 500"));
        });
        CircuitBreaker cb = circuitBreaker();
        var cliente = new ClienteLlmResiliente(fallando, cb, Duration.ofSeconds(2), new SimpleMeterRegistry());

        for (int i = 0; i < 4; i++) {
            StepVerifier.create(cliente.completar("s", "u")).expectError(LlmNoDisponibleException.class).verify();
        }
        assertThat(cb.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        StepVerifier.create(cliente.completar("s", "u"))
                .expectErrorSatisfies(e -> assertThat(e).isInstanceOf(LlmNoDisponibleException.class)
                        .hasMessage("circuit breaker abierto"))
                .verify();
        assertThat(invocaciones).hasValue(4);
    }

    @Test
    @DisplayName("Un proveedor lento se corta por timeout")
    void timeout() {
        var cliente = new ClienteLlmResiliente((s, u) -> Mono.never(), circuitBreaker(), Duration.ofMillis(200),
                new SimpleMeterRegistry());
        StepVerifier.create(cliente.completar("s", "u"))
                .expectErrorSatisfies(e -> assertThat(e).hasMessage("tiempo de espera agotado"))
                .verify(Duration.ofSeconds(5));
    }

    @Test
    @DisplayName("Registra la latencia de las llamadas exitosas")
    void registraLatencia() {
        var registro = new SimpleMeterRegistry();
        var cliente = new ClienteLlmResiliente((s, u) -> Mono.just("ok"), circuitBreaker(), Duration.ofSeconds(1),
                registro);
        StepVerifier.create(cliente.completar("s", "u")).expectNext("ok").verifyComplete();
        assertThat(registro.get("asistente.llm.latencia").tag("resultado", "exito").timer().count()).isEqualTo(1);
    }
}
