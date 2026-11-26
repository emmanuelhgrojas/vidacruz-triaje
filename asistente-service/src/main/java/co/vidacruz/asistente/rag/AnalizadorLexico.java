package co.vidacruz.asistente.rag;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Normalizacion para espanol clinico: minusculas, sin tildes, sin stopwords y "stemming" por
 * prefijo de 6 caracteres (hipertensiva/hipertension -> "hipert"; antibiotico/antibioticos -> "antibi").
 * Es deliberadamente simple, determinista y sin dependencias externas.
 */
public final class AnalizadorLexico {

    static final int LONGITUD_RAIZ = 6;

    private static final Set<String> STOPWORDS = Set.of(
            "el", "la", "los", "las", "un", "una", "unos", "unas", "de", "del", "al", "en", "y", "o", "u", "que",
            "se", "con", "por", "para", "es", "son", "cual", "cuales", "cuando", "como", "ante", "si", "no", "mas",
            "menos", "sin", "tras", "lo", "le", "les", "su", "sus", "hay", "debe", "deben", "esta", "este",
            "estos", "estas", "eso", "esa", "ese", "qu", "hago", "hacer", "puedo", "cuanto", "cuanta", "entre",
            "sobre", "segun", "desde", "hasta", "muy", "ya", "me", "mi", "nos", "ser", "fue", "era", "otro",
            "otra", "tiene", "tienen", "paciente", "pacientes", "donde", "quien", "cada", "todo", "toda", "todos",
            "todas");

    private AnalizadorLexico() {
    }

    public static List<String> terminos(String texto) {
        List<String> salida = new ArrayList<>();
        if (texto == null) {
            return salida;
        }
        String normalizado = Normalizer.normalize(texto.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        for (String palabra : normalizado.split("[^a-z0-9]+")) {
            if (palabra.length() < 3 || STOPWORDS.contains(palabra) || palabra.chars().allMatch(Character::isDigit)) {
                continue;
            }
            salida.add(palabra.length() > LONGITUD_RAIZ ? palabra.substring(0, LONGITUD_RAIZ) : palabra);
        }
        return salida;
    }
}
