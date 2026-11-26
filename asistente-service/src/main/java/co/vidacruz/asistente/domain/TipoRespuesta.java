package co.vidacruz.asistente.domain;

public enum TipoRespuesta {
    /** Respuesta generada, citada y verificada contra el corpus. */
    RESPONDIDA,
    /** No hay protocolo relevante: solo el aviso, sin contenido clinico. */
    SIN_PROTOCOLO,
    /** Hubo protocolos relacionados pero la respuesta del LLM no supero la verificacion: no se entrega. */
    NO_VERIFICABLE
}
