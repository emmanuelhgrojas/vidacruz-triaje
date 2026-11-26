package co.vidacruz.triage.domain;

/** Maquina de estados clinica (RF-02). */
public enum EstadoPaciente {
    REGISTRADO,
    EN_CONSULTA,
    ALTA;

    public boolean puedeTransicionarA(EstadoPaciente destino) {
        if (destino == null) {
            return false;
        }
        return switch (this) {
            case REGISTRADO -> destino == EN_CONSULTA || destino == ALTA;
            case EN_CONSULTA -> destino == ALTA;
            case ALTA -> false;
        };
    }

    public boolean esActivo() {
        return this != ALTA;
    }
}
