package co.vidacruz.asistente.application;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;

import co.vidacruz.asistente.config.AsistenteProperties;
import co.vidacruz.asistente.domain.Fuente;
import co.vidacruz.asistente.domain.RespuestaConsulta;
import co.vidacruz.asistente.domain.TipoRespuesta;
import co.vidacruz.asistente.llm.LlmClient;
import co.vidacruz.asistente.llm.LlmNoDisponibleException;
import co.vidacruz.asistente.rag.CorpusProtocolos;
import co.vidacruz.asistente.rag.FragmentoRecuperado;
import co.vidacruz.asistente.rag.RecuperadorProtocolos;
import co.vidacruz.asistente.rag.VerificadorFundamentacion;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import reactor.core.publisher.Mono;

/**
 * RF-04 parte A. Flujo anti-alucinacion (RN-05) en capas:
 * <ol>
 *   <li>Recuperacion con compuertas de relevancia; sin fragmentos -> "sin protocolo" y NO se llama al LLM.</li>
 *   <li>Prompt restringido al contexto, con salida JSON estructurada.</li>
 *   <li>Validacion: cada cita debe existir en el corpus y en lo recuperado; al menos una cita.</li>
 *   <li>Verificacion de fundamentacion lexica de la respuesta contra las fuentes citadas.</li>
 * </ol>
 * Cualquier fallo de validacion es "fail-closed": no se entrega contenido clinico.
 */
public class ConsultaClinicaService {

    private static final Logger log = LoggerFactory.getLogger(ConsultaClinicaService.class);

    record RespuestaLlm(String estado, String respuesta, List<Fuente> fuentes) {
    }

    private final RecuperadorProtocolos recuperador;
    private final CorpusProtocolos corpus;
    private final LlmClient llm;
    private final ObjectReader lector;
    private final AsistenteProperties.Rag config;
    private final MeterRegistry registry;

    public ConsultaClinicaService(RecuperadorProtocolos recuperador, CorpusProtocolos corpus, LlmClient llm,
                                  ObjectMapper mapper, AsistenteProperties.Rag config, MeterRegistry registry) {
        this.recuperador = recuperador;
        this.corpus = corpus;
        this.llm = llm;
        this.lector = mapper.readerFor(RespuestaLlm.class).without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        this.config = config;
        this.registry = registry;
    }

    public Mono<RespuestaConsulta> consultar(String pregunta) {
        return recuperador.recuperar(pregunta)
                .flatMap(fragmentos -> {
                    if (fragmentos.isEmpty()) {
                        log.info("Consulta sin protocolo relevante en el corpus; no se invoca al LLM");
                        return Mono.just(RespuestaConsulta.sinProtocolo());
                    }
                    List<Fuente> relacionados = fragmentos.stream().map(FragmentoRecuperado::fuente).distinct().toList();
                    return llm.completar(PromptClinico.SISTEMA, PromptClinico.mensaje(pregunta, fragmentos))
                            .onErrorMap(LlmNoDisponibleException.class,
                                    e -> new AsistenteNoDisponibleException(relacionados, e))
                            .map(texto -> validar(texto, pregunta, fragmentos, relacionados));
                })
                .doOnNext(r -> Counter.builder("asistente.consultas")
                        .description("Consultas al asistente por tipo de resultado")
                        .tag("tipo", r.tipo().name())
                        .register(registry).increment());
    }

    RespuestaConsulta validar(String textoLlm, String pregunta, List<FragmentoRecuperado> fragmentos,
                              List<Fuente> relacionados) {
        Optional<RespuestaLlm> parseada = parsear(textoLlm);
        if (parseada.isEmpty()) {
            return rechazar("salida del LLM no es JSON valido", relacionados);
        }
        RespuestaLlm r = parseada.get();
        if ("SIN_PROTOCOLO".equalsIgnoreCase(r.estado())) {
            return RespuestaConsulta.sinProtocolo();
        }
        if (r.respuesta() == null || r.respuesta().isBlank()) {
            return rechazar("respuesta vacia", relacionados);
        }
        if (r.fuentes() == null || r.fuentes().isEmpty()) {
            return rechazar("respuesta sin fuentes", relacionados);
        }
        Set<Fuente> citadas = new LinkedHashSet<>();
        for (Fuente citada : r.fuentes()) {
            Optional<Fuente> canonica = buscarEntreRecuperadas(citada, fragmentos);
            if (canonica.isEmpty() || !corpus.esFuenteValida(canonica.get())) {
                return rechazar("fuente inexistente o no recuperada: " + citada, relacionados);
            }
            citadas.add(canonica.get());
        }
        List<String> textosCitados = new ArrayList<>();
        fragmentos.stream().filter(f -> citadas.contains(f.fuente()))
                .forEach(f -> textosCitados.add(f.seccion().textoIndexable()));
        double fundamentacion = VerificadorFundamentacion.fundamentacion(r.respuesta(), textosCitados, pregunta);
        if (fundamentacion < config.fundamentacionMinima()) {
            return rechazar("fundamentacion insuficiente (%.2f)".formatted(fundamentacion), relacionados);
        }
        return new RespuestaConsulta(r.respuesta().trim(), List.copyOf(citadas), TipoRespuesta.RESPONDIDA,
                relacionados);
    }

    private Optional<RespuestaLlm> parsear(String texto) {
        if (texto == null) {
            return Optional.empty();
        }
        int inicio = texto.indexOf('{');
        int fin = texto.lastIndexOf('}');
        if (inicio < 0 || fin <= inicio) {
            return Optional.empty();
        }
        try {
            return Optional.of(lector.readValue(texto.substring(inicio, fin + 1)));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    /** Tolera diferencias de mayusculas/tildes en la cita y la mapea a la fuente canonica. */
    private static Optional<Fuente> buscarEntreRecuperadas(Fuente citada, List<FragmentoRecuperado> fragmentos) {
        if (citada == null || citada.protocolo() == null || citada.seccion() == null) {
            return Optional.empty();
        }
        return fragmentos.stream()
                .map(FragmentoRecuperado::fuente)
                .filter(f -> normalizar(f.protocolo()).equals(normalizar(citada.protocolo()))
                        && normalizar(f.seccion()).equals(normalizar(citada.seccion())))
                .findFirst();
    }

    private static String normalizar(String s) {
        return Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}", "").trim();
    }

    private RespuestaConsulta rechazar(String motivo, List<Fuente> relacionados) {
        log.warn("Respuesta del LLM rechazada por RN-05: {}", motivo);
        return RespuestaConsulta.noVerificable(relacionados);
    }
}
