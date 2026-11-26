package co.vidacruz.asistente.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;

import co.vidacruz.asistente.config.AsistenteProperties;
import co.vidacruz.asistente.domain.Fuente;
import co.vidacruz.asistente.domain.RespuestaConsulta;
import co.vidacruz.asistente.domain.TipoRespuesta;
import co.vidacruz.asistente.llm.LlmClient;
import co.vidacruz.asistente.llm.LlmNoDisponibleException;
import co.vidacruz.asistente.rag.CorpusProtocolos;
import co.vidacruz.asistente.rag.RecuperadorProtocolos;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/** RAG + RN-05 con el LLM mockeado. */
class ConsultaClinicaServiceTest {

    static final String Q_HIPERTENSION = "¿Cuáles son las medidas iniciales ante una crisis hipertensiva?";
    static final String Q_SEPSIS = "¿Cuándo se administra el primer antibiótico en sepsis?";
    static final String Q_DIABETES = "¿Cuál es el tratamiento de primera línea para la diabetes tipo 2?";

    static final AsistenteProperties.Rag CONFIG =
            new AsistenteProperties.Rag("classpath*:protocolos/*.md", 4, 0.20, 0.50, 0.50);
    static final CorpusProtocolos CORPUS = CorpusProtocolos.cargar(CONFIG.corpus());
    static final RecuperadorProtocolos RECUPERADOR = new RecuperadorProtocolos(CORPUS, CONFIG);

    LlmClient llm;
    SimpleMeterRegistry metricas;
    ConsultaClinicaService servicio;

    @BeforeEach
    void preparar() {
        llm = mock(LlmClient.class);
        metricas = new SimpleMeterRegistry();
        servicio = new ConsultaClinicaService(RECUPERADOR, CORPUS, llm, new ObjectMapper(), CONFIG, metricas);
    }

    private void llmResponde(String json) {
        when(llm.completar(anyString(), anyString())).thenReturn(Mono.just(json));
    }

    @Test
    @DisplayName("Consulta 1: crisis hipertensiva -> responde con PROTO-001 citado")
    void crisisHipertensiva() {
        llmResponde("""
                {"estado":"RESPONDIDA","respuesta":"Reconfirmar la presión tras 5 minutos de reposo, no reducir \
                la presión más de un 25% en la primera hora y vigilar signos de encefalopatía.",
                "fuentes":[{"protocolo":"PROTO-001","seccion":"Medidas iniciales"}]}""");

        StepVerifier.create(servicio.consultar(Q_HIPERTENSION))
                .assertNext(r -> {
                    assertThat(r.tipo()).isEqualTo(TipoRespuesta.RESPONDIDA);
                    assertThat(r.fuentes()).containsExactly(new Fuente("PROTO-001", "Medidas iniciales"));
                    assertThat(r.respuesta()).contains("25%");
                })
                .verifyComplete();

        ArgumentCaptor<String> mensaje = ArgumentCaptor.forClass(String.class);
        verify(llm).completar(anyString(), mensaje.capture());
        assertThat(mensaje.getValue()).contains("protocolo=PROTO-001").contains("seccion=Medidas iniciales")
                .contains("<pregunta>" + Q_HIPERTENSION + "</pregunta>").doesNotContain("PROTO-002");
        assertThat(metricas.counter("asistente.consultas", "tipo", "RESPONDIDA").count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("Consulta 2: primer antibiotico en sepsis -> responde con PROTO-002 citado")
    void sepsis() {
        llmResponde("""
                ```json
                {"estado":"RESPONDIDA","respuesta":"El antibiótico de amplio espectro se administra en la primera \
                hora, después de tomar lactato y hemocultivos.",
                "fuentes":[{"protocolo":"PROTO-002","seccion":"acciones iniciales"}]}
                ```""");

        StepVerifier.create(servicio.consultar(Q_SEPSIS))
                .assertNext(r -> {
                    assertThat(r.tipo()).isEqualTo(TipoRespuesta.RESPONDIDA);
                    // la cita se normaliza a la forma canonica del corpus
                    assertThat(r.fuentes()).containsExactly(new Fuente("PROTO-002", "Acciones iniciales"));
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("Consulta 3: diabetes tipo 2 -> 'no existe protocolo' sin invocar al LLM")
    void sinProtocoloNoLlamaAlLlm() {
        StepVerifier.create(servicio.consultar(Q_DIABETES))
                .assertNext(r -> {
                    assertThat(r.tipo()).isEqualTo(TipoRespuesta.SIN_PROTOCOLO);
                    assertThat(r.respuesta()).isEqualTo(RespuestaConsulta.AVISO_SIN_PROTOCOLO);
                    assertThat(r.fuentes()).isEmpty();
                    assertThat(r.protocolosRelacionados()).isEmpty();
                })
                .verifyComplete();
        verifyNoInteractions(llm);
    }

    @Test
    @DisplayName("RN-05: una fuente inventada (PROTO-999) invalida la respuesta")
    void rechazaFuenteInexistente() {
        llmResponde("""
                {"estado":"RESPONDIDA","respuesta":"Reconfirmar la presión tras 5 minutos de reposo.",
                "fuentes":[{"protocolo":"PROTO-999","seccion":"Medidas iniciales"}]}""");
        verificarNoVerificable(Q_HIPERTENSION);
    }

    @Test
    @DisplayName("RN-05: citar un protocolo real pero no recuperado para la pregunta invalida la respuesta")
    void rechazaFuenteNoRecuperada() {
        llmResponde("""
                {"estado":"RESPONDIDA","respuesta":"Lactato y hemocultivos antes del antibiótico.",
                "fuentes":[{"protocolo":"PROTO-002","seccion":"Acciones iniciales"}]}""");
        verificarNoVerificable(Q_HIPERTENSION);
    }

    @Test
    @DisplayName("RN-05: contenido inventado con una cita valida no supera la verificacion de fundamentacion")
    void rechazaContenidoNoFundamentado() {
        llmResponde("""
                {"estado":"RESPONDIDA","respuesta":"Administrar labetalol 20 mg intravenoso y enalapril oral, con \
                control de electrolitos y creatinina cada 6 horas.",
                "fuentes":[{"protocolo":"PROTO-001","seccion":"Medidas iniciales"}]}""");
        verificarNoVerificable(Q_HIPERTENSION);
    }

    @Test
    @DisplayName("RN-05: respuesta sin fuentes o salida no JSON -> no verificable")
    void rechazaSinFuentesONoJson() {
        llmResponde("{\"estado\":\"RESPONDIDA\",\"respuesta\":\"Reconfirmar la presión.\",\"fuentes\":[]}");
        verificarNoVerificable(Q_HIPERTENSION);

        llmResponde("Claro, la presión debe reducirse rápidamente con nifedipino.");
        verificarNoVerificable(Q_HIPERTENSION);
    }

    @Test
    @DisplayName("Si el LLM indica SIN_PROTOCOLO se responde solo el aviso")
    void llmIndicaSinProtocolo() {
        llmResponde("{\"estado\":\"SIN_PROTOCOLO\",\"respuesta\":\"\",\"fuentes\":[]}");
        StepVerifier.create(servicio.consultar(Q_HIPERTENSION))
                .assertNext(r -> {
                    assertThat(r.tipo()).isEqualTo(TipoRespuesta.SIN_PROTOCOLO);
                    assertThat(r.respuesta()).isEqualTo(RespuestaConsulta.AVISO_SIN_PROTOCOLO);
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("Modo degradado: LLM no disponible -> error con los protocolos relacionados")
    void llmNoDisponible() {
        when(llm.completar(anyString(), anyString()))
                .thenReturn(Mono.error(new LlmNoDisponibleException("circuit breaker abierto", null)));
        StepVerifier.create(servicio.consultar(Q_HIPERTENSION))
                .expectErrorSatisfies(e -> {
                    assertThat(e).isInstanceOf(AsistenteNoDisponibleException.class);
                    assertThat(((AsistenteNoDisponibleException) e).protocolosRelacionados())
                            .contains(new Fuente("PROTO-001", "Medidas iniciales"));
                })
                .verify();
    }

    @Test
    @DisplayName("Modo degradado no aplica a preguntas sin protocolo: se responde aunque el LLM este caido")
    void sinProtocoloFuncionaConLlmCaido() {
        when(llm.completar(anyString(), anyString())).thenReturn(Mono.error(new IllegalStateException("caido")));
        StepVerifier.create(servicio.consultar(Q_DIABETES))
                .assertNext(r -> assertThat(r.tipo()).isEqualTo(TipoRespuesta.SIN_PROTOCOLO))
                .verifyComplete();
    }

    private void verificarNoVerificable(String pregunta) {
        StepVerifier.create(servicio.consultar(pregunta))
                .assertNext(r -> {
                    assertThat(r.tipo()).isEqualTo(TipoRespuesta.NO_VERIFICABLE);
                    assertThat(r.respuesta()).isEqualTo(RespuestaConsulta.AVISO_NO_VERIFICABLE);
                    assertThat(r.fuentes()).isEmpty();
                    assertThat(r.protocolosRelacionados()).isNotEmpty();
                })
                .verifyComplete();
    }
}
