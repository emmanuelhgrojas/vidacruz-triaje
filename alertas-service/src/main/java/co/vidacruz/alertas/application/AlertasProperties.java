package co.vidacruz.alertas.application;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("alertas")
public record AlertasProperties(
        @DefaultValue Webhook webhook,
        @DefaultValue("alertas-notificador") String grupoNotificador,
        @DefaultValue("500") int historialMaximo,
        @DefaultValue("15s") Duration heartbeatSse,
        @DefaultValue("http://localhost:8081") String triageUrlPublica) {

    /**
     * @param url     webhook entrante (Microsoft Teams Workflows o Slack). Vacio = canal deshabilitado.
     * @param formato {@code teams} (Adaptive Card) o {@code slack} (texto).
     */
    public record Webhook(
            String url,
            @DefaultValue("teams") String formato,
            @DefaultValue("5s") Duration timeout,
            @DefaultValue("3") int reintentos) {

        public boolean habilitado() {
            return url != null && !url.isBlank();
        }
    }
}
