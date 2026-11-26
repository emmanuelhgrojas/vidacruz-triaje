package co.vidacruz.asistente.rag;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;

import co.vidacruz.asistente.config.AsistenteProperties;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Recuperacion (la "R" de RAG) con doble compuerta de relevancia: similitud coseno minima en el
 * vector store + cobertura lexica minima. Si ningun fragmento pasa, el servicio responde "sin
 * protocolo" sin invocar al LLM.
 */
public class RecuperadorProtocolos {

    private final VectorStore vectorStore;
    private final VectorizadorTfIdf vectorizador;
    private final CorpusProtocolos corpus;
    private final AsistenteProperties.Rag config;

    public RecuperadorProtocolos(CorpusProtocolos corpus, AsistenteProperties.Rag config) {
        this.corpus = corpus;
        this.config = config;
        this.vectorizador = VectorizadorTfIdf.entrenar(
                corpus.secciones().stream().map(SeccionProtocolo::textoIndexable).toList());
        SimpleVectorStore store = SimpleVectorStore.builder(new EmbeddingLexico(vectorizador)).build();
        store.add(corpus.secciones().stream()
                .map(s -> Document.builder()
                        .id(java.util.UUID.nameUUIDFromBytes(s.id().getBytes(java.nio.charset.StandardCharsets.UTF_8))
                                .toString())
                        .text(s.textoIndexable())
                        .metadata(Map.of("protocolo", s.codigo(), "seccion", s.seccion(), "titulo", s.titulo()))
                        .build())
                .toList());
        this.vectorStore = store;
    }

    /** La busqueda es CPU-bound y sincrona: se ejecuta fuera del event loop. */
    public Mono<List<FragmentoRecuperado>> recuperar(String pregunta) {
        return Mono.fromCallable(() -> buscar(pregunta)).subscribeOn(Schedulers.boundedElastic());
    }

    List<FragmentoRecuperado> buscar(String pregunta) {
        List<Document> documentos = vectorStore.similaritySearch(SearchRequest.builder()
                .query(pregunta)
                .topK(config.topK())
                .similarityThreshold(config.umbralSimilitud())
                .build());
        return documentos.stream()
                .map(d -> {
                    var fuente = new co.vidacruz.asistente.domain.Fuente(
                            String.valueOf(d.getMetadata().get("protocolo")),
                            String.valueOf(d.getMetadata().get("seccion")));
                    SeccionProtocolo seccion = corpus.seccion(fuente).orElseThrow();
                    double similitud = d.getScore() != null ? d.getScore() : 0.0;
                    return new FragmentoRecuperado(seccion, similitud,
                            vectorizador.cobertura(pregunta, seccion.textoIndexable()));
                })
                .filter(f -> f.cobertura() >= config.coberturaMinima())
                .sorted(Comparator.comparingDouble(FragmentoRecuperado::similitud).reversed())
                .toList();
    }
}
