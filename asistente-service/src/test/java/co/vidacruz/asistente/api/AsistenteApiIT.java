package co.vidacruz.asistente.api;

import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;

import co.vidacruz.asistente.llm.LlmClient;
import co.vidacruz.asistente.llm.LlmNoDisponibleException;
import reactor.core.publisher.Mono;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.security.api-keys=pruebas:" + AsistenteApiIT.API_KEY})
class AsistenteApiIT {

    static final String API_KEY = "clave-de-pruebas-0123456789";
    static final String TOPIC = "triaje.eventos";

    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.8.0");

    static {
        Startables.deepStart(REDIS, KAFKA).join();
        try (AdminClient admin = AdminClient.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG,
                KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(new NewTopic(TOPIC, 3, (short) 1))).all().get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("app.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @MockitoBean
    LlmClient llm;

    @Autowired
    WebTestClient cliente;

    WebTestClient api;

    @BeforeEach
    void preparar() {
        clearInvocations(llm);
        api = cliente.mutate().defaultHeader("X-API-Key", API_KEY).responseTimeout(Duration.ofSeconds(20)).build();
    }

    @Test
    @DisplayName("POST /asistente/consulta responde con contenido citado de PROTO-001")
    void consultaConCita() {
        when(llm.completar(anyString(), anyString())).thenReturn(Mono.just("""
                {"estado":"RESPONDIDA","respuesta":"Reconfirmar la presión tras 5 minutos de reposo y no reducir \
                la presión más de un 25% en la primera hora.",
                "fuentes":[{"protocolo":"PROTO-001","seccion":"Medidas iniciales"}]}"""));

        api.post().uri("/asistente/consulta").contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("pregunta", "¿Cuáles son las medidas iniciales ante una crisis hipertensiva?"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.tipo").isEqualTo("RESPONDIDA")
                .jsonPath("$.respuesta").isNotEmpty()
                .jsonPath("$.fuentes[0].protocolo").isEqualTo("PROTO-001")
                .jsonPath("$.fuentes[0].seccion").isEqualTo("Medidas iniciales");
    }

    @Test
    @DisplayName("Sin protocolo en el corpus: aviso explicito, sin contenido clinico y sin llamar al LLM")
    void consultaSinProtocolo() {
        api.post().uri("/asistente/consulta").contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("pregunta", "¿Cuál es el tratamiento de primera línea para la diabetes tipo 2?"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.tipo").isEqualTo("SIN_PROTOCOLO")
                .jsonPath("$.respuesta")
                .isEqualTo("No existe un protocolo disponible en el corpus oficial de VidaCruz para esta pregunta.")
                .jsonPath("$.fuentes.length()").isEqualTo(0);
        verify(llm, never()).completar(anyString(), anyString());
    }

    @Test
    @DisplayName("Modo degradado: LLM caido -> 503 con mensaje claro y protocolos relacionados")
    void modoDegradado() {
        when(llm.completar(anyString(), anyString()))
                .thenReturn(Mono.error(new LlmNoDisponibleException("circuit breaker abierto", null)));

        api.post().uri("/asistente/consulta").contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("pregunta", "¿Cuándo se administra el primer antibiótico en sepsis?"))
                .exchange()
                .expectStatus().isEqualTo(503)
                .expectHeader().valueEquals("Retry-After", "30")
                .expectBody()
                .jsonPath("$.modo").isEqualTo("DEGRADADO")
                .jsonPath("$.detail").value(d -> org.assertj.core.api.Assertions.assertThat((String) d)
                        .contains("modo degradado"))
                .jsonPath("$.protocolosRelacionados[0].protocolo").isEqualTo("PROTO-002");
    }

    @Test
    @DisplayName("Validacion y seguridad")
    void validacionYSeguridad() {
        api.post().uri("/asistente/consulta").contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("pregunta", "")).exchange()
                .expectStatus().isBadRequest()
                .expectBody().jsonPath("$.errores[0].campo").isEqualTo("pregunta");
        cliente.post().uri("/asistente/consulta").contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("pregunta", "criterios qSOFA")).exchange()
                .expectStatus().isUnauthorized();
        cliente.get().uri("/actuator/health/readiness").exchange().expectStatus().isOk();
    }

    @Test
    @DisplayName("GET /asistente/estado-urgencias reconstruye el estado desde Kafka (idempotente y tolerante al desorden)")
    void estadoUrgenciasDesdeEventos() {
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        UUID p3 = UUID.randomUUID();
        try (KafkaProducer<String, String> productor = productor()) {
            enviar(productor, evento(p1, "paciente_registrado", 1, "CRITICO", "REGISTRADO", false));
            enviar(productor, evento(p2, "paciente_registrado", 1, "URGENTE", "REGISTRADO", false));
            enviar(productor, evento(p3, "paciente_registrado", 1, "NO_URGENTE", "REGISTRADO", false));
            enviar(productor, evento(p2, "paciente_en_consulta", 2, "URGENTE", "EN_CONSULTA", false));
            enviar(productor, evento(p3, "paciente_alta", 2, "NO_URGENTE", "ALTA", false));
            enviar(productor, evento(p1, "paciente_escalado", 2, "CRITICO", "REGISTRADO", true));
            // Reentregas y eventos obsoletos: no deben alterar los conteos
            enviar(productor, evento(p3, "paciente_registrado", 1, "NO_URGENTE", "REGISTRADO", false));
            enviar(productor, evento(p2, "paciente_en_consulta", 2, "URGENTE", "EN_CONSULTA", false));
            enviar(productor, evento(p1, "paciente_escalado", 2, "CRITICO", "REGISTRADO", true));
            // Mensaje envenenado: se descarta sin bloquear el consumo
            productor.send(new ProducerRecord<>(TOPIC, "basura", "{esto no es json")).get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }

        await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(500)).untilAsserted(() ->
                api.get().uri("/asistente/estado-urgencias").exchange()
                        .expectStatus().isOk()
                        .expectBody()
                        .jsonPath("$.totalActivos").isEqualTo(2)
                        .jsonPath("$.porNivel.CRITICO").isEqualTo(1)
                        .jsonPath("$.porNivel.URGENTE").isEqualTo(1)
                        .jsonPath("$.porNivel.NO_URGENTE").isEqualTo(0)
                        .jsonPath("$.porNivel.URGENTE_2").isEqualTo(0)
                        .jsonPath("$.escaladosEnEspera.CRITICO").isEqualTo(1));
    }

    private static KafkaProducer<String, String> productor() {
        Properties p = new Properties();
        p.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        p.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        p.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        return new KafkaProducer<>(p);
    }

    private static void enviar(KafkaProducer<String, String> productor, Map.Entry<String, String> evento)
            throws Exception {
        productor.send(new ProducerRecord<>(TOPIC, evento.getKey(), evento.getValue())).get();
    }

    private static Map.Entry<String, String> evento(UUID paciente, String tipo, long version, String nivel,
                                                    String estado, boolean escalado) {
        String json = """
                {"eventId":"%s","tipo":"%s","schemaVersion":1,"ocurridoEn":"2030-01-01T10:00:00Z",
                 "pacienteId":"%s","version":%d,"nivel":"%s","prioridad":1,"slaMinutos":5,"estado":"%s",
                 "escalado":%s,"fechaRegistro":"2030-01-01T09:00:00Z","correlationId":"it"}"""
                .formatted(UUID.randomUUID(), tipo, paciente, version, nivel, estado, escalado);
        return Map.entry(paciente.toString(), json);
    }
}
