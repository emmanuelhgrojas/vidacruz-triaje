package co.vidacruz.asistente.rag;

import co.vidacruz.asistente.domain.Fuente;

public record FragmentoRecuperado(SeccionProtocolo seccion, double similitud, double cobertura) {

    public Fuente fuente() {
        return new Fuente(seccion.codigo(), seccion.seccion());
    }
}
