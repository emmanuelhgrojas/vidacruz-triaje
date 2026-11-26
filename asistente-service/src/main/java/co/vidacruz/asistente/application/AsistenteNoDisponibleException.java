package co.vidacruz.asistente.application;

import java.util.List;

import co.vidacruz.asistente.domain.Fuente;

/** Modo degradado: el LLM no esta disponible, pero si se conocen los protocolos relacionados. */
public class AsistenteNoDisponibleException extends RuntimeException {

    private final List<Fuente> protocolosRelacionados;

    public AsistenteNoDisponibleException(List<Fuente> protocolosRelacionados, Throwable causa) {
        super("El asistente clinico esta en modo degradado: el proveedor de IA no esta disponible ("
                + causa.getMessage() + "). Consulte directamente los protocolos relacionados.", causa);
        this.protocolosRelacionados = List.copyOf(protocolosRelacionados);
    }

    public List<Fuente> protocolosRelacionados() {
        return protocolosRelacionados;
    }
}
