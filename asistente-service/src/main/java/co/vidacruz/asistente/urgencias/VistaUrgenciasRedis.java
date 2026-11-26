package co.vidacruz.asistente.urgencias;

import java.time.Clock;
import java.util.List;
import java.util.Map;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import co.vidacruz.asistente.config.AsistenteProperties;
import reactor.core.publisher.Mono;

/**
 * Read model en Redis. La actualizacion es un script Lua atomico e idempotente por
 * (pacienteId, version): reentregas y desorden de eventos no alteran los conteos.
 */
@Component
public class VistaUrgenciasRedis {

    private static final RedisScript<Long> APLICAR_EVENTO =
            RedisScript.of(new ClassPathResource("redis/aplicar_evento.lua"), Long.class);

    private final ReactiveStringRedisTemplate redis;
    private final Clock clock;
    private final String clavePacientes;
    private final String claveActivos;
    private final String claveEscalados;

    public VistaUrgenciasRedis(ReactiveStringRedisTemplate redis, Clock clock, AsistenteProperties propiedades) {
        this.redis = redis;
        this.clock = clock;
        String prefijo = propiedades.urgencias().prefijoRedis();
        this.clavePacientes = prefijo + ":pacientes";
        this.claveActivos = prefijo + ":activos-por-nivel";
        this.claveEscalados = prefijo + ":escalados-por-nivel";
    }

    /** @return true si el evento cambio la vista; false si era duplicado/obsoleto. */
    public Mono<Boolean> aplicar(EventoTriaje e) {
        return redis.execute(APLICAR_EVENTO, List.of(clavePacientes, claveActivos, claveEscalados),
                        List.of(e.pacienteId().toString(), String.valueOf(e.version()), e.nivel(),
                                e.activo() ? "1" : "0", e.escaladoEnEspera() ? "1" : "0"))
                .next()
                .map(resultado -> resultado == 1L);
    }

    public Mono<EstadoUrgencias> consultar() {
        return Mono.zip(leer(claveActivos), leer(claveEscalados))
                .map(t -> EstadoUrgencias.de(t.getT1(), t.getT2(), clock.instant()));
    }

    private Mono<Map<String, Long>> leer(String clave) {
        return redis.<String, String>opsForHash().entries(clave)
                .collectMap(Map.Entry::getKey, e -> Long.parseLong(e.getValue()));
    }
}
