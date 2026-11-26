package co.vidacruz.asistente.llm;

import reactor.core.publisher.Mono;

/** Puerto hacia el proveedor de LLM (mockeable en pruebas). */
public interface LlmClient {

    Mono<String> completar(String instruccionesSistema, String mensajeUsuario);
}
