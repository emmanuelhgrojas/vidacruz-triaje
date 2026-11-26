package co.vidacruz.platform.security;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.security.reactive.ReactiveSecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.reactive.ReactiveUserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authentication.AuthenticationWebFilter;
import org.springframework.security.web.server.authentication.ServerAuthenticationEntryPointFailureHandler;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

/**
 * Autenticacion stateless por API key en el encabezado {@code X-API-Key}.
 * Los endpoints de actuator para probes/metricas quedan publicos (configurable).
 */
@AutoConfiguration(before = {ReactiveSecurityAutoConfiguration.class, ReactiveUserDetailsServiceAutoConfiguration.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
@EnableWebFluxSecurity
@EnableConfigurationProperties(ApiKeyProperties.class)
public class ApiKeySecurityAutoConfiguration {

    public static final String HEADER = "X-API-Key";

    @Bean
    @ConditionalOnMissingBean
    ApiKeyAuthenticationManager apiKeyAuthenticationManager(ApiKeyProperties properties) {
        Map<String, String> claves = properties.clientePorClave();
        if (properties.enabled() && claves.isEmpty()) {
            throw new IllegalStateException(
                    "La seguridad esta habilitada pero no hay API keys. Defina APP_SECURITY_API_KEYS=cliente:clave");
        }
        return new ApiKeyAuthenticationManager(claves);
    }

    @Bean
    @ConditionalOnMissingBean(SecurityWebFilterChain.class)
    SecurityWebFilterChain apiKeySecurityWebFilterChain(ServerHttpSecurity http,
                                                        ApiKeyProperties properties,
                                                        ApiKeyAuthenticationManager manager) {
        ServerAuthenticationEntryPoint entryPoint = (exchange, ex) -> escribirProblema(exchange,
                HttpStatus.UNAUTHORIZED, "Se requiere una API key valida en el encabezado " + HEADER);

        http.csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .requestCache(ServerHttpSecurity.RequestCacheSpec::disable)
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance());

        if (!properties.enabled()) {
            return http.authorizeExchange(a -> a.anyExchange().permitAll()).build();
        }

        AuthenticationWebFilter filtro = new AuthenticationWebFilter(manager);
        filtro.setServerAuthenticationConverter(exchange -> Mono
                .justOrEmpty(exchange.getRequest().getHeaders().getFirst(HEADER))
                .filter(StringUtils::hasText)
                .map(clave -> new PreAuthenticatedAuthenticationToken(clave, clave)));
        filtro.setAuthenticationFailureHandler(new ServerAuthenticationEntryPointFailureHandler(entryPoint));

        return http
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler((exchange, ex) -> escribirProblema(exchange, HttpStatus.FORBIDDEN,
                                "Acceso denegado")))
                .authorizeExchange(a -> a
                        .pathMatchers(properties.publicPaths().toArray(String[]::new)).permitAll()
                        .anyExchange().authenticated())
                .addFilterAt(filtro, SecurityWebFiltersOrder.AUTHENTICATION)
                .build();
    }

    static Mono<Void> escribirProblema(ServerWebExchange exchange, HttpStatus status, String detalle) {
        var response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        String json = "{\"type\":\"about:blank\",\"title\":\"" + status.getReasonPhrase() + "\",\"status\":"
                + status.value() + ",\"detail\":\"" + detalle + "\",\"instance\":\""
                + exchange.getRequest().getPath().value().replace("\"", "") + "\"}";
        DataBuffer buffer = response.bufferFactory().wrap(json.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }
}
