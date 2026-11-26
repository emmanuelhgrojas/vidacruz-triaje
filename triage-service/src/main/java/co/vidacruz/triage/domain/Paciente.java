package co.vidacruz.triage.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Agregado paciente (inmutable). {@code version} crece con cada cambio y ordena los eventos. */
public record Paciente(
        UUID id,
        String nombreCompleto,
        int edad,
        SignosVitales signos,
        String quejaPrincipal,
        NivelTriaje nivel,
        int slaMinutos,
        EstadoPaciente estado,
        boolean escalado,
        Instant fechaRegistro,
        Instant fechaEstado,
        Instant fechaEscalado,
        long version) {

    public static Paciente registrar(UUID id, String nombreCompleto, int edad, SignosVitales signos,
                                     String quejaPrincipal, NivelTriaje nivel, int slaMinutos, Instant ahora) {
        return new Paciente(id, nombreCompleto, edad, signos, quejaPrincipal, nivel, slaMinutos,
                EstadoPaciente.REGISTRADO, false, ahora, ahora, null, 1L);
    }

    public Duration tiempoEnEstadoActual(Instant ahora) {
        Duration d = Duration.between(fechaEstado, ahora);
        return d.isNegative() ? Duration.ZERO : d;
    }

    public Instant venceSla() {
        return fechaRegistro.plus(Duration.ofMinutes(slaMinutos));
    }

    /** SLA vencido: sigue esperando (REGISTRADO) y ya paso el tiempo maximo de su nivel. */
    public boolean slaVencido(Instant ahora) {
        return estado == EstadoPaciente.REGISTRADO && ahora.isAfter(venceSla());
    }
}
