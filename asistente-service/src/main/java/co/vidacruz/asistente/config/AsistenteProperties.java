package co.vidacruz.asistente.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("asistente")
public record AsistenteProperties(@DefaultValue Rag rag, @DefaultValue Llm llm, @DefaultValue Urgencias urgencias) {

    /**
     * @param umbralSimilitud     similitud coseno minima de un fragmento para considerarlo relevante
     * @param coberturaMinima     fraccion minima del peso IDF de la pregunta presente en el fragmento
     * @param fundamentacionMinima fraccion minima de terminos de la respuesta presentes en las fuentes citadas
     */
    public record Rag(
            @DefaultValue("classpath*:protocolos/*.md") String corpus,
            @DefaultValue("4") int topK,
            @DefaultValue("0.20") double umbralSimilitud,
            @DefaultValue("0.50") double coberturaMinima,
            @DefaultValue("0.50") double fundamentacionMinima) {
    }

    public record Llm(
            @DefaultValue("llm") String circuitBreaker,
            @DefaultValue("20s") Duration timeout) {
    }

    public record Urgencias(
            @DefaultValue("true") boolean consumidorHabilitado,
            @DefaultValue("asistente-estado-urgencias") String grupoConsumidor,
            @DefaultValue("urgencias") String prefijoRedis) {
    }
}
