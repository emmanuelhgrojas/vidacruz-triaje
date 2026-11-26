package co.vidacruz.asistente.llm;

import java.time.Duration;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import reactor.core.publisher.Mono;

/**
 * Decorador de resiliencia y observabilidad sobre el LLM: timeout + circuit breaker (Resilience4j)
 * + metrica de latencia {@code asistente.llm.latencia}. Cualquier falla se traduce a
 * {@link LlmNoDisponibleException}, que el API convierte en 503 (modo degradado).
 */
public class ClienteLlmResiliente implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(ClienteLlmResiliente.class);

    private final LlmClient delegado;
    private final CircuitBreaker circuitBreaker;
    private final Duration timeout;
    private final MeterRegistry registry;

    public ClienteLlmResiliente(LlmClient delegado, CircuitBreaker circuitBreaker, Duration timeout,
                                MeterRegistry registry) {
        this.delegado = delegado;
        this.circuitBreaker = circuitBreaker;
        this.timeout = timeout;
        this.registry = registry;
    }

    @Override
    public Mono<String> completar(String instruccionesSistema, String mensajeUsuario) {
        return Mono.defer(() -> {
                    Timer.Sample muestra = Timer.start(registry);
                    return delegado.completar(instruccionesSistema, mensajeUsuario)
                            .timeout(timeout)
                            .doOnSuccess(r -> muestra.stop(timer("exito")))
                            .doOnError(e -> muestra.stop(timer("error")));
                })
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .onErrorMap(e -> !(e instanceof LlmNoDisponibleException), e -> {
                    String motivo = motivo(e);
                    log.warn("LLM no disponible ({}), estado circuit breaker={}", motivo, circuitBreaker.getState());
                    return new LlmNoDisponibleException(motivo, e);
                });
    }

    private Timer timer(String resultado) {
        return Timer.builder("asistente.llm.latencia")
                .description("Latencia de las llamadas al proveedor de LLM")
                .tag("resultado", resultado)
                .publishPercentileHistogram()
                .register(registry);
    }

    static String motivo(Throwable e) {
        if (e instanceof CallNotPermittedException) {
            return "circuit breaker abierto";
        }
        if (e instanceof TimeoutException) {
            return "tiempo de espera agotado";
        }
        return "error del proveedor: " + e.getClass().getSimpleName();
    }
}
