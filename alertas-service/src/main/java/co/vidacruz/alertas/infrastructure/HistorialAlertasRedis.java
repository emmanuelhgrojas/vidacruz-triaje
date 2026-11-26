package co.vidacruz.alertas.infrastructure;

import java.time.Duration;
import java.util.List;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;

import co.vidacruz.alertas.application.AlertasProperties;
import co.vidacruz.alertas.domain.AlertaEscalamiento;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Historial de alertas (para quien se conecta tarde) + deduplicacion por eventId. */
@Component
public class HistorialAlertasRedis {

    static final String CLAVE_RECIENTES = "alertas:recientes";
    public static final String CANAL = "alertas:canal";
    static final Duration TTL_DEDUPLICACION = Duration.ofDays(7);
    private static final RedisScript<Long> REGISTRAR =
            RedisScript.of(new ClassPathResource("redis/registrar_alerta.lua"), Long.class);

    private final ReactiveStringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final AlertasProperties propiedades;

    public HistorialAlertasRedis(ReactiveStringRedisTemplate redis, ObjectMapper mapper,
                                 AlertasProperties propiedades) {
        this.redis = redis;
        this.mapper = mapper;
        this.propiedades = propiedades;
    }

    /** @return true si la alerta es nueva; false si ese evento ya habia generado alerta. */
    public Mono<Boolean> registrarSiEsNueva(AlertaEscalamiento alerta) {
        return Mono.fromCallable(() -> mapper.writeValueAsString(alerta))
                .flatMap(json -> redis.execute(REGISTRAR,
                                List.of("alertas:procesado:" + alerta.id(), CLAVE_RECIENTES),
                                List.of(json, String.valueOf(TTL_DEDUPLICACION.toSeconds()),
                                        String.valueOf(propiedades.historialMaximo())))
                        .next())
                .map(r -> r == 1L);
    }

    /** Redis Pub/Sub: cada replica reenvia la alerta a sus clientes SSE conectados. */
    public Mono<Void> difundir(AlertaEscalamiento alerta) {
        return Mono.fromCallable(() -> mapper.writeValueAsString(alerta))
                .flatMap(json -> redis.convertAndSend(CANAL, json))
                .onErrorResume(e -> Mono.empty())
                .then();
    }

    public Flux<AlertaEscalamiento> escucharDifusion() {
        return redis.listenToChannel(CANAL)
                .handle((mensaje, sink) -> {
                    try {
                        sink.next(mapper.readValue(mensaje.getMessage(), AlertaEscalamiento.class));
                    } catch (Exception e) {
                        // mensaje invalido: se ignora
                    }
                });
    }

    public Flux<AlertaEscalamiento> recientes(int limite) {
        return redis.opsForList().range(CLAVE_RECIENTES, 0, limite - 1L)
                .handle((json, sink) -> {
                    try {
                        sink.next(mapper.readValue(json, AlertaEscalamiento.class));
                    } catch (Exception e) {
                        // Entrada corrupta: se omite
                    }
                });
    }
}
