package co.vidacruz.platform.web;

import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;

import io.micrometer.context.ContextRegistry;

@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
public class WebPlatformAutoConfiguration {

    static {
        // Copia el correlationId del Reactor Context al MDC (requiere spring.reactor.context-propagation=auto)
        ContextRegistry.getInstance().registerThreadLocalAccessor(
                CorrelationIdWebFilter.CLAVE,
                () -> MDC.get(CorrelationIdWebFilter.CLAVE),
                valor -> MDC.put(CorrelationIdWebFilter.CLAVE, valor),
                () -> MDC.remove(CorrelationIdWebFilter.CLAVE));
    }

    @Bean
    CorrelationIdWebFilter correlationIdWebFilter() {
        return new CorrelationIdWebFilter();
    }

    @Bean
    ManejadorErroresComunes manejadorErroresComunes() {
        return new ManejadorErroresComunes();
    }
}
