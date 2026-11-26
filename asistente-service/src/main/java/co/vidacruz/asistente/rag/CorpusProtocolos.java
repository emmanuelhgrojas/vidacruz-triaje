package co.vidacruz.asistente.rag;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import co.vidacruz.asistente.domain.Fuente;

/**
 * Corpus oficial de protocolos, cargado una vez al arrancar. Es la fuente de verdad para validar que
 * toda cita del asistente exista (RN-05).
 */
public class CorpusProtocolos {

    private final List<SeccionProtocolo> secciones;
    private final Set<Fuente> fuentesValidas;

    public CorpusProtocolos(List<SeccionProtocolo> secciones) {
        this.secciones = List.copyOf(secciones);
        this.fuentesValidas = secciones.stream()
                .map(s -> new Fuente(s.codigo(), s.seccion()))
                .collect(Collectors.toUnmodifiableSet());
    }

    public static CorpusProtocolos cargar(String patron) {
        try {
            Resource[] recursos = new PathMatchingResourcePatternResolver().getResources(patron);
            List<SeccionProtocolo> secciones = new ArrayList<>();
            for (Resource r : recursos) {
                String contenido = r.getContentAsString(StandardCharsets.UTF_8);
                secciones.addAll(LectorProtocolos.leer(contenido, String.valueOf(r.getFilename())));
            }
            if (secciones.isEmpty()) {
                throw new IllegalStateException("No se encontraron protocolos en " + patron);
            }
            secciones.sort(Comparator.comparing(SeccionProtocolo::codigo));
            return new CorpusProtocolos(secciones);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo cargar el corpus de protocolos", e);
        }
    }

    public List<SeccionProtocolo> secciones() {
        return secciones;
    }

    public boolean esFuenteValida(Fuente fuente) {
        return fuente != null && fuentesValidas.contains(fuente);
    }

    public Optional<SeccionProtocolo> seccion(Fuente fuente) {
        return secciones.stream()
                .filter(s -> s.codigo().equals(fuente.protocolo()) && s.seccion().equals(fuente.seccion()))
                .findFirst();
    }
}
