package co.vidacruz.asistente.rag;

import java.util.ArrayList;
import java.util.List;

/**
 * Parser del formato de protocolos (markdown con encabezado):
 * <pre>
 * codigo: PROTO-001
 * titulo: Crisis Hipertensiva, manejo inicial
 * ---
 * ## Definicion
 * texto...
 * </pre>
 */
public final class LectorProtocolos {

    private LectorProtocolos() {
    }

    public static List<SeccionProtocolo> leer(String contenido, String origen) {
        String codigo = null;
        String titulo = null;
        String seccionActual = null;
        StringBuilder texto = new StringBuilder();
        boolean enCuerpo = false;
        List<SeccionProtocolo> secciones = new ArrayList<>();
        for (String linea : contenido.split("\\R")) {
            String l = linea.strip();
            if (!enCuerpo) {
                if (l.startsWith("codigo:")) {
                    codigo = l.substring("codigo:".length()).strip();
                } else if (l.startsWith("titulo:")) {
                    titulo = l.substring("titulo:".length()).strip();
                } else if (l.equals("---")) {
                    enCuerpo = true;
                }
                continue;
            }
            if (l.startsWith("## ")) {
                agregar(secciones, codigo, titulo, seccionActual, texto);
                seccionActual = l.substring(3).strip();
                texto.setLength(0);
            } else if (!l.isEmpty()) {
                texto.append(texto.isEmpty() ? "" : " ").append(l);
            }
        }
        agregar(secciones, codigo, titulo, seccionActual, texto);
        if (codigo == null || titulo == null || secciones.isEmpty()) {
            throw new IllegalStateException("Protocolo invalido en " + origen + ": requiere codigo, titulo y secciones");
        }
        return secciones;
    }

    private static void agregar(List<SeccionProtocolo> destino, String codigo, String titulo, String seccion,
                                StringBuilder texto) {
        if (seccion != null && !texto.isEmpty()) {
            destino.add(new SeccionProtocolo(codigo, titulo, seccion, texto.toString()));
        }
    }
}
