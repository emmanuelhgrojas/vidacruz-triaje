package co.vidacruz.triage.domain;

public class TransicionInvalidaException extends RuntimeException {

    private final EstadoPaciente desde;
    private final EstadoPaciente hacia;

    public TransicionInvalidaException(EstadoPaciente desde, EstadoPaciente hacia) {
        super("Transicion de estado no permitida: " + desde + " -> " + hacia
                + ". Transiciones validas: REGISTRADO -> EN_CONSULTA, REGISTRADO -> ALTA, EN_CONSULTA -> ALTA");
        this.desde = desde;
        this.hacia = hacia;
    }

    public EstadoPaciente desde() {
        return desde;
    }

    public EstadoPaciente hacia() {
        return hacia;
    }
}
