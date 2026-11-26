package co.vidacruz.platform.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ReactiveAuthenticationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;

import reactor.core.publisher.Mono;

/** Valida la API key con comparacion en tiempo constante (evita timing attacks). */
public class ApiKeyAuthenticationManager implements ReactiveAuthenticationManager {

    static final String ROL = "ROLE_CLIENTE_API";

    private final Map<String, String> clientePorClave;

    public ApiKeyAuthenticationManager(Map<String, String> clientePorClave) {
        this.clientePorClave = Map.copyOf(clientePorClave);
    }

    @Override
    public Mono<Authentication> authenticate(Authentication authentication) {
        String presentada = String.valueOf(authentication.getCredentials());
        return Mono.justOrEmpty(buscarCliente(presentada))
                .<Authentication>map(cliente -> new PreAuthenticatedAuthenticationToken(
                        cliente, null, List.of(new SimpleGrantedAuthority(ROL))))
                .switchIfEmpty(Mono.error(new BadCredentialsException("API key invalida")));
    }

    private Optional<String> buscarCliente(String presentada) {
        byte[] bytesPresentada = presentada.getBytes(StandardCharsets.UTF_8);
        String encontrado = null;
        // Se recorren todas las claves para no filtrar por tiempo cual coincidio.
        for (Map.Entry<String, String> entrada : clientePorClave.entrySet()) {
            if (MessageDigest.isEqual(bytesPresentada, entrada.getKey().getBytes(StandardCharsets.UTF_8))) {
                encontrado = entrada.getValue();
            }
        }
        return Optional.ofNullable(encontrado);
    }
}
