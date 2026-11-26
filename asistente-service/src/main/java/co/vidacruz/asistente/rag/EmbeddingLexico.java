package co.vidacruz.asistente.rag;

import java.util.ArrayList;
import java.util.List;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

/**
 * Adaptador del {@link VectorizadorTfIdf} a la abstraccion {@link EmbeddingModel} de Spring AI, para
 * usarlo con cualquier {@code VectorStore}. Sustituible por un modelo de embeddings remoto sin tocar
 * el recuperador (ver ADR-0003).
 */
public class EmbeddingLexico implements EmbeddingModel {

    private final VectorizadorTfIdf vectorizador;

    public EmbeddingLexico(VectorizadorTfIdf vectorizador) {
        this.vectorizador = vectorizador;
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<Embedding> embeddings = new ArrayList<>();
        List<String> textos = request.getInstructions();
        for (int i = 0; i < textos.size(); i++) {
            embeddings.add(new Embedding(vectorizador.vectorizar(textos.get(i)), i));
        }
        return new EmbeddingResponse(embeddings);
    }

    @Override
    public float[] embed(Document document) {
        return vectorizador.vectorizar(document.getText());
    }

    @Override
    public int dimensions() {
        return vectorizador.dimensiones();
    }
}
