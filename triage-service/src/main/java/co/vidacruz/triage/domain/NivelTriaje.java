package co.vidacruz.triage.domain;

/** Niveles de triaje (RN-01). La prioridad 1 es la de mayor gravedad. */
public enum NivelTriaje {
    CRITICO(1),
    URGENTE(2),
    URGENTE_2(3),
    NO_URGENTE(4),
    NO_URGENTE_2(5);

    private final int prioridad;

    NivelTriaje(int prioridad) {
        this.prioridad = prioridad;
    }

    public int prioridad() {
        return prioridad;
    }
}
