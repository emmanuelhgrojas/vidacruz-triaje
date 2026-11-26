package co.vidacruz.asistente.urgencias;

import java.util.UUID;

/**
 * Vista del asistente sobre el evento publicado por triage (tolerant reader: solo los campos que
 * necesita; los desconocidos se ignoran). Ver docs/eventos.md.
 */
public record EventoTriaje(
        UUID eventId,
        String tipo,
        Integer schemaVersion,
        UUID pacienteId,
        Long version,
        String nivel,
        String estado,
        Boolean escalado,
        String correlationId) {

    public boolean esValido() {
        return pacienteId != null && version != null && nivel != null && estado != null;
    }

    public boolean activo() {
        return !"ALTA".equals(estado);
    }

    public boolean escaladoEnEspera() {
        return "REGISTRADO".equals(estado) && Boolean.TRUE.equals(escalado);
    }
}
