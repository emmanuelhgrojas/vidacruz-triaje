package co.vidacruz.asistente.urgencias;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record EstadoUrgencias(
        long totalActivos,
        Map<String, Long> porNivel,
        Map<String, Long> escaladosEnEspera,
        String fuente,
        Instant consultadoEn) {

    static final List<String> NIVELES = List.of("CRITICO", "URGENTE", "URGENTE_2", "NO_URGENTE", "NO_URGENTE_2");

    static EstadoUrgencias de(Map<String, Long> activos, Map<String, Long> escalados, Instant ahora) {
        Map<String, Long> porNivel = completar(activos);
        return new EstadoUrgencias(porNivel.values().stream().mapToLong(Long::longValue).sum(), porNivel,
                completar(escalados), "proyeccion del topic triaje.eventos (Redis)", ahora);
    }

    private static Map<String, Long> completar(Map<String, Long> valores) {
        Map<String, Long> resultado = new LinkedHashMap<>();
        NIVELES.forEach(n -> resultado.put(n, Math.max(0L, valores.getOrDefault(n, 0L))));
        return resultado;
    }
}
