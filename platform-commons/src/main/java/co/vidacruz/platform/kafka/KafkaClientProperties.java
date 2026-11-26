package co.vidacruz.platform.kafka;

import java.util.HashMap;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.StringUtils;

/**
 * Conexion a Kafka. En local apunta al broker de docker-compose; en Azure al endpoint Kafka de
 * Event Hubs (SASL_SSL + PLAIN con la connection string inyectada desde un Secret).
 */
@ConfigurationProperties("app.kafka")
public record KafkaClientProperties(
        @DefaultValue("localhost:9092") String bootstrapServers,
        @DefaultValue("triaje.eventos") String topic,
        String securityProtocol,
        String saslMechanism,
        String saslJaasConfig,
        @DefaultValue("true") boolean idempotenciaProductor) {

    public Map<String, Object> configuracionComun() {
        Map<String, Object> cfg = new HashMap<>();
        cfg.put("bootstrap.servers", bootstrapServers);
        if (StringUtils.hasText(securityProtocol)) {
            cfg.put("security.protocol", securityProtocol);
        }
        if (StringUtils.hasText(saslMechanism)) {
            cfg.put("sasl.mechanism", saslMechanism);
        }
        if (StringUtils.hasText(saslJaasConfig)) {
            cfg.put("sasl.jaas.config", saslJaasConfig);
        }
        return cfg;
    }
}
