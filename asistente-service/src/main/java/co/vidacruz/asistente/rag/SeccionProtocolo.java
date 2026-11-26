package co.vidacruz.asistente.rag;

/** Unidad de recuperacion: una seccion de un protocolo clinico. */
public record SeccionProtocolo(String codigo, String titulo, String seccion, String contenido) {

    /** Texto indexado: incluye titulo y seccion para que tambien participen en la busqueda. */
    public String textoIndexable() {
        return titulo + ". " + seccion + ": " + contenido;
    }

    public String id() {
        return codigo + "#" + seccion;
    }
}
