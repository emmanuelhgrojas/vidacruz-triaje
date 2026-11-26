package co.vidacruz.asistente.rag;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Control anti-alucinacion posterior a la generacion: mide que fraccion de los terminos de contenido
 * de la respuesta aparece en los fragmentos citados (o en la propia pregunta). Una respuesta que
 * introduce farmacos, dosis o criterios ausentes del corpus queda por debajo del umbral.
 */
public final class VerificadorFundamentacion {

    private VerificadorFundamentacion() {
    }

    public static double fundamentacion(String respuesta, List<String> textosCitados, String pregunta) {
        List<String> terminosRespuesta = AnalizadorLexico.terminos(respuesta);
        if (terminosRespuesta.isEmpty()) {
            return 0;
        }
        Set<String> permitidos = new HashSet<>(AnalizadorLexico.terminos(pregunta));
        textosCitados.forEach(t -> permitidos.addAll(AnalizadorLexico.terminos(t)));
        long fundamentados = terminosRespuesta.stream().filter(permitidos::contains).count();
        return (double) fundamentados / terminosRespuesta.size();
    }
}
