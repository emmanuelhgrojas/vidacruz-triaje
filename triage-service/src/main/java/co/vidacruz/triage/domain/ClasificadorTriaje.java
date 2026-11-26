package co.vidacruz.triage.domain;

import java.text.Normalizer;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * Implementacion pura (sin dependencias de framework) de la RN-01.
 *
 * <p>Se evaluan los niveles en orden de gravedad y gana el primero que se cumple, por lo que si
 * aplican condiciones de varios niveles rige el mas grave. El nivel 5 solo es alcanzable cuando el
 * paciente ya clasifico como nivel 4 por signos vitales y su queja es administrativa.
 */
public final class ClasificadorTriaje {

    public static final List<String> QUEJAS_ADMINISTRATIVAS_POR_DEFECTO = List.of(
            "documentos", "recoleccion de resultados", "renovacion de recetario", "vacunacion", "seguimiento");

    private final List<String> quejasAdministrativas;

    public ClasificadorTriaje() {
        this(QUEJAS_ADMINISTRATIVAS_POR_DEFECTO);
    }

    public ClasificadorTriaje(Collection<String> quejasAdministrativas) {
        this.quejasAdministrativas = quejasAdministrativas.stream().map(ClasificadorTriaje::normalizar).toList();
    }

    public NivelTriaje clasificar(SignosVitales s, String quejaPrincipal) {
        if (esCritico(s)) {
            return NivelTriaje.CRITICO;
        }
        if (esUrgente(s)) {
            return NivelTriaje.URGENTE;
        }
        if (esUrgente2(s)) {
            return NivelTriaje.URGENTE_2;
        }
        return esQuejaAdministrativa(quejaPrincipal) ? NivelTriaje.NO_URGENTE_2 : NivelTriaje.NO_URGENTE;
    }

    static boolean esCritico(SignosVitales s) {
        return s.frecuenciaCardiaca() < 40 || s.frecuenciaCardiaca() > 120
                || s.spo2() < 90
                || s.presionSistolica() < 90
                || s.gcs() <= 8;
    }

    static boolean esUrgente(SignosVitales s) {
        return (s.spo2() >= 90 && s.spo2() <= 93)
                || (s.presionSistolica() >= 90 && s.presionSistolica() <= 100)
                || s.temperatura() >= 38.5
                || (s.gcs() >= 9 && s.gcs() <= 13);
    }

    static boolean esUrgente2(SignosVitales s) {
        return (s.frecuenciaCardiaca() >= 90 && s.frecuenciaCardiaca() <= 120)
                || (s.temperatura() >= 38.0 && s.temperatura() < 38.5)
                || s.dolor() >= 7;
    }

    /**
     * Una queja es administrativa si, normalizada (minusculas y sin tildes), contiene alguna de las
     * frases de la lista. Ej.: "Renovacion de recetario mensual" -> administrativa.
     */
    boolean esQuejaAdministrativa(String queja) {
        if (queja == null || queja.isBlank()) {
            return false;
        }
        String normalizada = normalizar(queja);
        return quejasAdministrativas.stream().anyMatch(normalizada::contains);
    }

    static String normalizar(String texto) {
        String sinTildes = Normalizer.normalize(texto.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        return sinTildes.replaceAll("\\s+", " ").trim();
    }
}
