package co.vidacruz.platform.security;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.StringUtils;

/**
 * Configuracion de autenticacion por API key.
 *
 * <p>{@code app.security.api-keys} (variable de entorno {@code APP_SECURITY_API_KEYS}) tiene el
 * formato {@code cliente1:clave1,cliente2:clave2}. Nunca se definen claves por defecto en el codigo:
 * si la seguridad esta habilitada y no hay claves, el servicio no arranca (fail-fast).
 */
@ConfigurationProperties("app.security")
public record ApiKeyProperties(
        @DefaultValue("true") boolean enabled,
        String apiKeys,
        @DefaultValue({"/actuator/health/**", "/actuator/info", "/actuator/prometheus"}) List<String> publicPaths) {

    /** @return mapa clave -> identificador del cliente. */
    public Map<String, String> clientePorClave() {
        Map<String, String> resultado = new LinkedHashMap<>();
        if (!StringUtils.hasText(apiKeys)) {
            return resultado;
        }
        for (String par : apiKeys.split(",")) {
            String limpio = par.trim();
            if (limpio.isEmpty()) {
                continue;
            }
            int separador = limpio.indexOf(':');
            if (separador <= 0 || separador == limpio.length() - 1) {
                throw new IllegalStateException(
                        "Formato invalido en app.security.api-keys. Esperado cliente:clave[,cliente:clave]");
            }
            String clave = limpio.substring(separador + 1).trim();
            if (clave.length() < 16) {
                throw new IllegalStateException("Las API keys deben tener al menos 16 caracteres");
            }
            resultado.put(clave, limpio.substring(0, separador).trim());
        }
        return resultado;
    }
}
