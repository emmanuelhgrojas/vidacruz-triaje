package co.vidacruz.asistente.config;

import java.time.Clock;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.fasterxml.jackson.databind.ObjectMapper;

import co.vidacruz.asistente.application.ConsultaClinicaService;
import co.vidacruz.asistente.llm.ClienteLlmResiliente;
import co.vidacruz.asistente.llm.LlmClient;
import co.vidacruz.asistente.llm.SpringAiLlmClient;
import co.vidacruz.asistente.rag.CorpusProtocolos;
import co.vidacruz.asistente.rag.RecuperadorProtocolos;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.MeterRegistry;

@Configuration
public class AsistenteConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    CorpusProtocolos corpusProtocolos(AsistenteProperties propiedades) {
        return CorpusProtocolos.cargar(propiedades.rag().corpus());
    }

    @Bean
    RecuperadorProtocolos recuperadorProtocolos(CorpusProtocolos corpus, AsistenteProperties propiedades) {
        return new RecuperadorProtocolos(corpus, propiedades.rag());
    }

    @Bean
    LlmClient llmClient(ChatModel chatModel, CircuitBreakerRegistry circuitBreakers, AsistenteProperties propiedades,
                        MeterRegistry registry) {
        return new ClienteLlmResiliente(new SpringAiLlmClient(chatModel),
                circuitBreakers.circuitBreaker(propiedades.llm().circuitBreaker()),
                propiedades.llm().timeout(), registry);
    }

    @Bean
    ConsultaClinicaService consultaClinicaService(RecuperadorProtocolos recuperador, CorpusProtocolos corpus,
                                                  LlmClient llm, ObjectMapper mapper,
                                                  AsistenteProperties propiedades, MeterRegistry registry) {
        return new ConsultaClinicaService(recuperador, corpus, llm, mapper, propiedades.rag(), registry);
    }
}
