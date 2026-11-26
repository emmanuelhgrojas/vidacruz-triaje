package co.vidacruz.triage.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import co.vidacruz.triage.application.EscalamientoService;
import reactor.test.StepVerifier;

/**
 * Pruebas de integracion end-to-end del servicio de triage contra PostgreSQL y Kafka reales
 * (Testcontainers). El escalamiento automatico se desactiva y se invoca a mano con un reloj controlado.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "triage.escalamiento.habilitado=false",
        "triage.outbox.intervalo=200ms",
        "app.security.api-keys=pruebas:" + TriageApiIT.API_KEY,
        "DB_PASSWORD=no-usado"})
class TriageApiIT {

    static final String API_KEY = "clave-de-pruebas-0123456789";
    static final String TOPIC = "triaje.eventos";

    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.8.0");

    static {
        Startables.deepStart(POSTGRES, KAFKA).join();
    }

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry registry) {
        registry.add("spring.r2dbc.url", () -> "r2dbc:postgresql://%s:%d/%s".formatted(POSTGRES.getHost(),
                POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT), POSTGRES.getDatabaseName()));
        registry.add("spring.r2dbc.username", POSTGRES::getUsername);
        registry.add("spring.r2dbc.password", POSTGRES::getPassword);
        registry.add("spring.flyway.url", POSTGRES::getJdbcUrl);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
        registry.add("app.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @TestConfiguration
    static class ConfiguracionPruebas {
        @Bean
        @Primary
        RelojMutable relojMutable() {
            return new RelojMutable(Instant.parse("2030-01-01T00:00:00Z"));
        }
    }

    @Autowired
    WebTestClient cliente;
    @Autowired
    RelojMutable reloj;
    @Autowired
    EscalamientoService escalamiento;
    @Autowired
    DatabaseClient db;

    final ObjectMapper mapper = new ObjectMapper();
    WebTestClient api;

    @BeforeEach
    void configurarCliente() {
        // Por defecto los registros caen en una fecha neutra que no interfiere con el reporte ni el SLA
        reloj.fijar(Instant.parse("2029-01-01T00:00:00Z"));
        api = cliente.mutate()
                .defaultHeader("X-API-Key", API_KEY)
                .responseTimeout(Duration.ofSeconds(20))
                .build();
    }

    // ------------------------------------------------------------------ RF-01

    @DisplayName("RF-01: registra y clasifica los pacientes de referencia E1-E6")
    @ParameterizedTest(name = "{0} -> {9} (SLA {10} min)")
    @CsvSource(delimiter = '|', textBlock = """
            E1 | 130 | 180 | 110 | 97 | 36.8 | 8 | 15 | Dolor torácico           | CRITICO      | 5
            E2 |  95 | 150 |  95 | 91 | 37.0 | 4 | 15 | Dificultad para respirar | URGENTE      | 10
            E3 |  88 | 130 |  85 | 98 | 38.2 | 6 | 15 | Fiebre                   | URGENTE_2    | 30
            E4 |  72 | 120 |  80 | 99 | 36.5 | 2 | 15 | Herida por cortar        | NO_URGENTE   | 60
            E5 |  70 | 115 |  75 | 99 | 36.4 | 0 | 15 | Renovación de recetario  | NO_URGENTE_2 | 120
            E6 |  35 |  80 |  50 | 85 | 35.9 | 0 |  6 | Inconsciente             | CRITICO      | 5
            """)
    void registraYClasifica(String caso, int fc, int pas, int pad, int spo2, double temp, int dolor, int gcs,
                            String queja, String nivel, int sla) {
        api.post().uri("/triage/pacientes").contentType(MediaType.APPLICATION_JSON)
                .bodyValue(paciente("Paciente " + caso, fc, pas, pad, spo2, temp, dolor, gcs, queja))
                .exchange()
                .expectStatus().isCreated()
                .expectHeader().exists("Location")
                .expectHeader().exists("X-Correlation-Id")
                .expectBody()
                .jsonPath("$.id").isNotEmpty()
                .jsonPath("$.nivel").isEqualTo(nivel)
                .jsonPath("$.slaMinutos").isEqualTo(sla)
                .jsonPath("$.estado").isEqualTo("REGISTRADO")
                .jsonPath("$.fechaRegistro").isNotEmpty();
    }

    @Test
    @DisplayName("RF-01: valor fuera de rango -> 400 indicando el campo")
    void rechazaValoresFueraDeRango() {
        api.post().uri("/triage/pacientes").contentType(MediaType.APPLICATION_JSON)
                .bodyValue(paciente("Juan Perez", 300, 120, 80, 98, 36.5, 0, 15, "Mareo"))
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.errores[0].campo").isEqualTo("frecuenciaCardiaca")
                .jsonPath("$.errores[0].mensaje").isEqualTo("debe estar entre 20 y 250 bpm")
                .jsonPath("$.detail").value(d -> assertThat((String) d).contains("frecuenciaCardiaca"));
    }

    @Test
    @DisplayName("RF-01: la diastolica debe ser menor que la sistolica")
    void rechazaDiastolicaMayorOIgual() {
        api.post().uri("/triage/pacientes").contentType(MediaType.APPLICATION_JSON)
                .bodyValue(paciente("Ana Gomez", 80, 120, 120, 98, 36.5, 0, 15, "Cefalea"))
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.errores[0].campo").isEqualTo("presionDiastolica")
                .jsonPath("$.errores[0].mensaje").isEqualTo("debe ser menor que presionSistolica");
    }

    @Test
    @DisplayName("RF-01: campos obligatorios y nombre corto")
    void rechazaCamposFaltantes() {
        Map<String, Object> cuerpo = paciente("Al", 80, 120, 80, 98, 36.5, 0, 15, "Tos");
        cuerpo.remove("gcs");
        api.post().uri("/triage/pacientes").contentType(MediaType.APPLICATION_JSON).bodyValue(cuerpo)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.errores[?(@.campo == 'gcs')]").exists()
                .jsonPath("$.errores[?(@.campo == 'nombreCompleto')]").exists();
    }

    @Test
    @DisplayName("Seguridad: sin API key -> 401; las probes son publicas")
    void exigeApiKey() {
        cliente.get().uri("/triage/pacientes/" + UUID.randomUUID()).exchange().expectStatus().isUnauthorized();
        cliente.get().uri("/triage/pacientes/" + UUID.randomUUID()).header("X-API-Key", "clave-incorrecta-123456")
                .exchange().expectStatus().isUnauthorized();
        cliente.get().uri("/actuator/health/readiness").exchange().expectStatus().isOk();
        cliente.get().uri("/actuator/health/liveness").exchange().expectStatus().isOk();
    }

    // ------------------------------------------------------------------ RF-02

    @Test
    @DisplayName("RF-02: flujo completo REGISTRADO -> EN_CONSULTA -> ALTA con auditoria y eventos ordenados")
    void flujoDeEstadosCompleto() {
        UUID id = registrar("Carlos Ruiz", 88, 130, 85, 98, 38.2, 6, 15, "Fiebre");

        cambiarEstado(id, "EN_CONSULTA").expectStatus().isOk()
                .expectBody().jsonPath("$.estado").isEqualTo("EN_CONSULTA");
        cambiarEstado(id, "ALTA").expectStatus().isOk()
                .expectBody().jsonPath("$.estado").isEqualTo("ALTA");

        api.get().uri("/triage/pacientes/{id}", id).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.estado").isEqualTo("ALTA")
                .jsonPath("$.flags.escalado").isEqualTo(false)
                .jsonPath("$.tiempoEnEstadoActual").isNotEmpty()
                .jsonPath("$.tiempoEnEstadoActualSegundos").isNumber()
                .jsonPath("$.version").isEqualTo(3);

        api.get().uri("/triage/pacientes/{id}/auditoria", id).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(3)
                .jsonPath("$[0].tipoEvento").isEqualTo("paciente_registrado")
                .jsonPath("$[1].estadoAnterior").isEqualTo("REGISTRADO")
                .jsonPath("$[1].estadoNuevo").isEqualTo("EN_CONSULTA")
                .jsonPath("$[1].tipoEvento").isEqualTo("paciente_en_consulta")
                .jsonPath("$[2].estadoAnterior").isEqualTo("EN_CONSULTA")
                .jsonPath("$[2].tipoEvento").isEqualTo("paciente_alta");

        List<JsonNode> eventos = eventosDelPaciente(id, 3, Duration.ZERO);
        assertThat(eventos).extracting(e -> e.get("tipo").asText())
                .containsExactly("paciente_registrado", "paciente_en_consulta", "paciente_alta");
        assertThat(eventos).extracting(e -> e.get("version").asLong()).containsExactly(1L, 2L, 3L);
        assertThat(eventos.get(0).get("nivel").asText()).isEqualTo("URGENTE_2");
        assertThat(eventos.get(0).has("nombreCompleto")).as("el evento no expone datos personales").isFalse();
    }

    @Test
    @DisplayName("RF-02: alta directa desde REGISTRADO")
    void altaDirecta() {
        UUID id = registrar("Maria Lopez", 70, 115, 75, 99, 36.4, 0, 15, "Documentos");
        cambiarEstado(id, "ALTA").expectStatus().isOk().expectBody().jsonPath("$.estado").isEqualTo("ALTA");
    }

    @Test
    @DisplayName("RF-02: transiciones invalidas -> 409 con mensaje descriptivo")
    void transicionesInvalidas() {
        UUID id = registrar("Pedro Diaz", 72, 120, 80, 99, 36.5, 2, 15, "Herida");
        cambiarEstado(id, "REGISTRADO").expectStatus().isEqualTo(409);
        cambiarEstado(id, "ALTA").expectStatus().isOk();
        cambiarEstado(id, "EN_CONSULTA").expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.estadoActual").isEqualTo("ALTA")
                .jsonPath("$.estadoSolicitado").isEqualTo("EN_CONSULTA")
                .jsonPath("$.detail").value(d -> assertThat((String) d).contains("ALTA -> EN_CONSULTA"));

        // Una transicion rechazada no deja rastro en auditoria
        api.get().uri("/triage/pacientes/{id}/auditoria", id).exchange()
                .expectBody().jsonPath("$.length()").isEqualTo(2);
    }

    @Test
    @DisplayName("RF-02: estado desconocido -> 400; paciente inexistente -> 404")
    void erroresDeEntrada() {
        UUID id = registrar("Lucia Mora", 72, 120, 80, 99, 36.5, 2, 15, "Herida");
        api.patch().uri("/triage/pacientes/{id}/estado", id).contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("estado", "OPERADO")).exchange().expectStatus().isBadRequest();
        api.get().uri("/triage/pacientes/{id}", UUID.randomUUID()).exchange().expectStatus().isNotFound();
        cambiarEstado(UUID.randomUUID(), "ALTA").expectStatus().isNotFound();
    }

    // ------------------------------------------------------------------ RF-03 / RN-03

    @Test
    @DisplayName("RF-03/RN-03: escala una sola vez y nunca a pacientes en consulta")
    void escalamientoIdempotente() {
        reloj.fijar(Instant.parse("2031-03-01T10:00:00Z"));
        UUID esperando = registrar("Critico Esperando", 130, 180, 110, 97, 36.8, 8, 15, "Dolor torácico");
        UUID atendido = registrar("Critico Atendido", 130, 180, 110, 97, 36.8, 8, 15, "Dolor torácico");
        cambiarEstado(atendido, "EN_CONSULTA").expectStatus().isOk();

        reloj.avanzar(Duration.ofMinutes(4));
        escalamiento.ejecutarCiclo().block();
        api.get().uri("/triage/pacientes/{id}", esperando).exchange()
                .expectBody().jsonPath("$.flags.escalado").isEqualTo(false);

        reloj.avanzar(Duration.ofMinutes(2)); // 6 min > SLA 5 min
        Long primerCiclo = escalamiento.ejecutarCiclo().block();
        Long segundoCiclo = escalamiento.ejecutarCiclo().block();
        assertThat(primerCiclo).isGreaterThanOrEqualTo(1L);
        assertThat(segundoCiclo).as("segundo ciclo no debe escalar a nadie").isZero();

        api.get().uri("/triage/pacientes/{id}", esperando).exchange()
                .expectBody()
                .jsonPath("$.flags.escalado").isEqualTo(true)
                .jsonPath("$.flags.fechaEscalado").isEqualTo("2031-03-01T10:06:00Z")
                .jsonPath("$.estado").isEqualTo("REGISTRADO");
        api.get().uri("/triage/pacientes/{id}", atendido).exchange()
                .expectBody().jsonPath("$.flags.escalado").isEqualTo(false);

        api.get().uri("/triage/pacientes/{id}/auditoria", esperando).exchange()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(2)
                .jsonPath("$[1].tipoEvento").isEqualTo("paciente_escalado");

        // Exactamente un evento paciente_escalado en Kafka (se escucha 3 s extra buscando duplicados)
        List<JsonNode> eventos = eventosDelPaciente(esperando, 2, Duration.ofSeconds(3));
        assertThat(eventos).filteredOn(e -> e.get("tipo").asText().equals("paciente_escalado")).hasSize(1);
        assertThat(eventosDelPaciente(atendido, 2, Duration.ofSeconds(2)))
                .noneMatch(e -> e.get("tipo").asText().equals("paciente_escalado"));
    }

    // ------------------------------------------------------------------ RF-05

    @Test
    @DisplayName("RF-05: reporte por hora con conteos por nivel, promedio y p95 de espera")
    void reporteDeOperacion() {
        reloj.fijar(Instant.parse("2030-06-01T08:05:00Z"));
        UUID a = registrar("Reporte A", 130, 180, 110, 97, 36.8, 8, 15, "Dolor torácico"); // CRITICO
        UUID b = registrar("Reporte B", 72, 120, 80, 99, 36.5, 2, 15, "Herida");            // NO_URGENTE
        registrar("Reporte C", 70, 115, 75, 99, 36.4, 0, 15, "Vacunación");                 // NO_URGENTE_2
        reloj.fijar(Instant.parse("2030-06-01T08:15:00Z"));
        cambiarEstado(a, "EN_CONSULTA").expectStatus().isOk(); // espera 10 min
        reloj.fijar(Instant.parse("2030-06-01T08:25:00Z"));
        cambiarEstado(b, "EN_CONSULTA").expectStatus().isOk(); // espera 20 min
        reloj.fijar(Instant.parse("2030-06-01T09:10:00Z"));
        UUID d = registrar("Reporte D", 95, 150, 95, 91, 37.0, 4, 15, "Disnea");          // URGENTE
        reloj.fijar(Instant.parse("2030-06-01T09:40:00Z"));
        cambiarEstado(d, "EN_CONSULTA").expectStatus().isOk(); // espera 30 min

        api.get().uri("/triage/reportes/operacion?desde=2030-06-01T08:00:00Z&hasta=2030-06-01T11:00:00Z")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.horas.length()").isEqualTo(3)
                .jsonPath("$.horas[0].hora").isEqualTo("2030-06-01T08:00:00Z")
                .jsonPath("$.horas[0].totalRegistrados").isEqualTo(3)
                .jsonPath("$.horas[0].porNivel.CRITICO").isEqualTo(1)
                .jsonPath("$.horas[0].porNivel.NO_URGENTE").isEqualTo(1)
                .jsonPath("$.horas[0].porNivel.NO_URGENTE_2").isEqualTo(1)
                .jsonPath("$.horas[0].porNivel.URGENTE").isEqualTo(0)
                .jsonPath("$.horas[0].atendidos").isEqualTo(2)
                .jsonPath("$.horas[0].esperaPromedioMinutos").isEqualTo(15.0)
                .jsonPath("$.horas[0].esperaP95Minutos").isEqualTo(20.0)
                .jsonPath("$.horas[1].totalRegistrados").isEqualTo(1)
                .jsonPath("$.horas[1].porNivel.URGENTE").isEqualTo(1)
                .jsonPath("$.horas[1].esperaPromedioMinutos").isEqualTo(30.0)
                .jsonPath("$.horas[1].esperaP95Minutos").isEqualTo(30.0)
                .jsonPath("$.horas[2].totalRegistrados").isEqualTo(0)
                .jsonPath("$.horas[2].esperaPromedioMinutos").doesNotExist();
    }

    @Test
    @DisplayName("RF-05: rango invalido -> 400")
    void reporteConRangoInvalido() {
        api.get().uri("/triage/reportes/operacion?desde=2030-06-02T00:00:00Z&hasta=2030-06-01T00:00:00Z")
                .exchange().expectStatus().isBadRequest();
        api.get().uri("/triage/reportes/operacion?desde=no-es-fecha&hasta=2030-06-01T00:00:00Z")
                .exchange().expectStatus().isBadRequest();
    }

    // ------------------------------------------------------------------ RN-04

    @Test
    @DisplayName("RN-04: la auditoria es inmutable incluso por SQL directo")
    void auditoriaInmutable() {
        registrar("Auditoria Fija", 72, 120, 80, 99, 36.5, 2, 15, "Herida");
        StepVerifier.create(db.sql("DELETE FROM auditoria").fetch().rowsUpdated())
                .expectErrorMatches(e -> e.getMessage().contains("inmutable"))
                .verify();
        StepVerifier.create(db.sql("UPDATE auditoria SET detalle = 'x'").fetch().rowsUpdated())
                .expectErrorMatches(e -> e.getMessage().contains("inmutable"))
                .verify();
    }

    // ------------------------------------------------------------------ utilidades

    private UUID registrar(String nombre, int fc, int pas, int pad, int spo2, double temp, int dolor, int gcs,
                           String queja) {
        JsonNode respuesta = api.post().uri("/triage/pacientes").contentType(MediaType.APPLICATION_JSON)
                .bodyValue(paciente(nombre, fc, pas, pad, spo2, temp, dolor, gcs, queja))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(JsonNode.class).returnResult().getResponseBody();
        assertThat(respuesta).isNotNull();
        return UUID.fromString(respuesta.get("id").asText());
    }

    private WebTestClient.ResponseSpec cambiarEstado(UUID id, String estado) {
        return api.patch().uri("/triage/pacientes/{id}/estado", id).contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("estado", estado)).exchange();
    }

    private static Map<String, Object> paciente(String nombre, int fc, int pas, int pad, int spo2, double temp,
                                                int dolor, int gcs, String queja) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("nombreCompleto", nombre);
        cuerpo.put("edad", 45);
        cuerpo.put("frecuenciaCardiaca", fc);
        cuerpo.put("presionSistolica", pas);
        cuerpo.put("presionDiastolica", pad);
        cuerpo.put("spo2", spo2);
        cuerpo.put("temperatura", temp);
        cuerpo.put("dolor", dolor);
        cuerpo.put("gcs", gcs);
        cuerpo.put("quejaPrincipal", queja);
        return cuerpo;
    }

    /** Lee triaje.eventos desde el inicio hasta encontrar {@code minimo} eventos del paciente. */
    private List<JsonNode> eventosDelPaciente(UUID id, int minimo, Duration escuchaExtra) {
        Properties p = new Properties();
        p.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        p.put(ConsumerConfig.GROUP_ID_CONFIG, "pruebas-" + UUID.randomUUID());
        p.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        p.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        p.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        List<JsonNode> encontrados = new ArrayList<>();
        try (KafkaConsumer<String, String> consumidor = new KafkaConsumer<>(p)) {
            consumidor.subscribe(List.of(TOPIC));
            long limite = System.currentTimeMillis() + 30_000;
            long finExtra = Long.MAX_VALUE;
            while (System.currentTimeMillis() < Math.min(limite, finExtra)) {
                for (ConsumerRecord<String, String> r : consumidor.poll(Duration.ofMillis(500))) {
                    if (id.toString().equals(r.key())) {
                        encontrados.add(mapper.readTree(r.value()));
                    }
                }
                if (encontrados.size() >= minimo && finExtra == Long.MAX_VALUE) {
                    finExtra = System.currentTimeMillis() + escuchaExtra.toMillis();
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("Error leyendo Kafka", e);
        }
        assertThat(encontrados).as("eventos del paciente %s", id).hasSizeGreaterThanOrEqualTo(minimo);
        return encontrados;
    }
}
