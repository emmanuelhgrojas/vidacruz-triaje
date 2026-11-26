package co.vidacruz.asistente.llm;

/** El proveedor de IA fallo, excedio el timeout o el circuit breaker esta abierto. */
public class LlmNoDisponibleException extends RuntimeException {

    public LlmNoDisponibleException(String motivo, Throwable causa) {
        super(motivo, causa);
    }
}
