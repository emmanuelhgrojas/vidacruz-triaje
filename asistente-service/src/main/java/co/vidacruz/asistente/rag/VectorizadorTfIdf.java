package co.vidacruz.asistente.rag;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Embedding lexico TF-IDF ajustado sobre el corpus de protocolos.
 *
 * <p>Dimensiones = vocabulario del corpus + 1 "cubeta" para terminos desconocidos. La cubeta acumula
 * el peso de los terminos de la consulta que no existen en el corpus (con el IDF maximo), de modo que
 * una pregunta sobre un tema ausente ("diabetes tipo 2") tiene norma alta y similitud coseno baja con
 * todos los protocolos: es la base de la deteccion de "sin protocolo".
 */
public final class VectorizadorTfIdf {

    private final Map<String, Integer> indice;
    private final double[] idf;
    private final double idfDesconocido;

    private VectorizadorTfIdf(Map<String, Integer> indice, double[] idf, double idfDesconocido) {
        this.indice = indice;
        this.idf = idf;
        this.idfDesconocido = idfDesconocido;
    }

    public static VectorizadorTfIdf entrenar(List<String> documentos) {
        if (documentos.isEmpty()) {
            throw new IllegalArgumentException("El corpus no puede estar vacio");
        }
        Map<String, Integer> frecuenciaDocumental = new LinkedHashMap<>();
        for (String doc : documentos) {
            AnalizadorLexico.terminos(doc).stream().distinct()
                    .forEach(t -> frecuenciaDocumental.merge(t, 1, Integer::sum));
        }
        int n = documentos.size();
        Map<String, Integer> indice = new HashMap<>();
        double[] idf = new double[frecuenciaDocumental.size()];
        int i = 0;
        for (Map.Entry<String, Integer> e : frecuenciaDocumental.entrySet()) {
            indice.put(e.getKey(), i);
            idf[i] = Math.log((n + 1.0) / (e.getValue() + 1.0)) + 1.0;
            i++;
        }
        return new VectorizadorTfIdf(Map.copyOf(indice), idf, Math.log(n + 1.0) + 1.0);
    }

    public int dimensiones() {
        return idf.length + 1;
    }

    public float[] vectorizar(String texto) {
        float[] vector = new float[dimensiones()];
        double desconocidos = 0;
        for (Map.Entry<String, Integer> e : frecuencias(texto).entrySet()) {
            double tf = 1.0 + Math.log(e.getValue());
            Integer pos = indice.get(e.getKey());
            if (pos != null) {
                vector[pos] = (float) (tf * idf[pos]);
            } else {
                double w = tf * idfDesconocido;
                desconocidos += w * w;
            }
        }
        vector[idf.length] = (float) Math.sqrt(desconocidos);
        return vector;
    }

    /**
     * Fraccion del peso IDF de la consulta que aparece en el documento. Evita falsos positivos en los
     * que la consulta coincide solo en terminos genericos ("manejo inicial del infarto" vs. el titulo
     * "Crisis hipertensiva, manejo inicial").
     */
    public double cobertura(String consulta, String documento) {
        var terminosDocumento = new java.util.HashSet<>(AnalizadorLexico.terminos(documento));
        double total = 0;
        double cubierto = 0;
        for (String termino : frecuencias(consulta).keySet()) {
            Integer pos = indice.get(termino);
            double peso = pos != null ? idf[pos] : idfDesconocido;
            total += peso;
            if (terminosDocumento.contains(termino)) {
                cubierto += peso;
            }
        }
        return total == 0 ? 0 : cubierto / total;
    }

    private static Map<String, Integer> frecuencias(String texto) {
        Map<String, Integer> tf = new HashMap<>();
        for (String t : AnalizadorLexico.terminos(texto)) {
            tf.merge(t, 1, Integer::sum);
        }
        return tf;
    }

    public static double coseno(float[] a, float[] b) {
        double punto = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            punto += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return na == 0 || nb == 0 ? 0 : punto / (Math.sqrt(na) * Math.sqrt(nb));
    }
}
