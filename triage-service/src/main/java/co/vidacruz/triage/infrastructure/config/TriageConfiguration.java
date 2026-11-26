package co.vidacruz.triage.infrastructure.config;

import java.time.Clock;
import java.util.Map;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import co.vidacruz.platform.kafka.KafkaClientProperties;
import co.vidacruz.triage.application.TriageProperties;
import co.vidacruz.triage.domain.ClasificadorTriaje;
import reactor.kafka.sender.KafkaSender;
import reactor.kafka.sender.SenderOptions;

@Configuration
@EnableConfigurationProperties(TriageProperties.class)
public class TriageConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    ClasificadorTriaje clasificadorTriaje(TriageProperties propiedades) {
        return new ClasificadorTriaje(propiedades.quejasAdministrativas());
    }

    /**
     * Productor idempotente (acks=all). Es perezoso: no conecta hasta el primer envio, por lo que el
     * API de triaje arranca y opera aunque Kafka no este disponible (los eventos esperan en el outbox).
     */
    @Bean(destroyMethod = "close")
    KafkaSender<String, String> kafkaSender(KafkaClientProperties kafka) {
        Map<String, Object> cfg = kafka.configuracionComun();
        cfg.put(ProducerConfig.CLIENT_ID_CONFIG, "triage-service");
        cfg.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        cfg.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        cfg.put(ProducerConfig.ACKS_CONFIG, "all");
        // Idempotencia del productor: activa en Kafka; configurable porque no todos los brokers
        // compatibles (p. ej. algunos tiers de Azure Event Hubs) la soportan.
        cfg.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, kafka.idempotenciaProductor());
        cfg.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 10_000);
        cfg.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 15_000);
        cfg.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 10_000);
        return KafkaSender.create(SenderOptions.<String, String>create(cfg).maxInFlight(256));
    }
}
