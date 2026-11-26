package co.vidacruz.platform.kafka;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@AutoConfiguration
@EnableConfigurationProperties(KafkaClientProperties.class)
public class KafkaPlatformAutoConfiguration {
}
