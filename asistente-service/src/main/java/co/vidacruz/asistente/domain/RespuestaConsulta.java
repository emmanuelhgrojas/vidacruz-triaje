package co.vidacruz.asistente.domain;

import java.util.List;

/**
 * Respuesta del asistente. {@code fuentes} solo contiene citas verificadas; {@code protocolosRelacionados}
 * lista lo recuperado (sin contenido generado) para que el medico pueda ir al documento original.
 */
public record RespuestaConsulta(
        String respuesta,
        List<Fuente> fuentes,
        TipoRespuesta tipo,
        List<Fuente> protocolosRelacionados) {

    public static final String AVISO_SIN_PROTOCOLO =
            "No existe un protocolo disponible en el corpus oficial de VidaCruz para esta pregunta.";
    public static final String AVISO_NO_VERIFICABLE =
            "No fue posible generar una respuesta verificable contra los protocolos oficiales. "
                    + "Consulte directamente los protocolos relacionados.";

    public static RespuestaConsulta sinProtocolo() {
        return new RespuestaConsulta(AVISO_SIN_PROTOCOLO, List.of(), TipoRespuesta.SIN_PROTOCOLO, List.of());
    }

    public static RespuestaConsulta noVerificable(List<Fuente> relacionados) {
        return new RespuestaConsulta(AVISO_NO_VERIFICABLE, List.of(), TipoRespuesta.NO_VERIFICABLE, relacionados);
    }
}
