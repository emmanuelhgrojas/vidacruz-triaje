package co.vidacruz.alertas.infrastructure;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

import co.vidacruz.alertas.application.AlertasProperties;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.MeterRegistry;

@Configuration
public class AlertasConfiguration {

    @Bean
    NotificadorWebhook notificadorWebhook(WebClient.Builder builder, AlertasProperties propiedades,
                                          CircuitBreakerRegistry circuitBreakers, MeterRegistry registry) {
        return new NotificadorWebhook(builder.build(), propiedades.webhook(),
                circuitBreakers.circuitBreaker("webhook"), registry);
    }
}
