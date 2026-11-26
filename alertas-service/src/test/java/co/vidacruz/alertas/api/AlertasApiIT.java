package co.vidacruz.alertas.api;

import static org.awaitility.Awaitility.await;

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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.security.api-keys=pruebas:" + AlertasApiIT.API_KEY})
class AlertasApiIT {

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

    @Autowired
    WebTestClient cliente;

    @Test
    @DisplayName("RF-06: un paciente_escalado genera exactamente una alerta aunque el evento se reentregue")
    void generaUnaAlertaPorEscalamiento() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID paciente = UUID.randomUUID();
        String escalado = """
                {"eventId":"%s","tipo":"paciente_escalado","schemaVersion":1,"ocurridoEn":"2030-01-01T10:06:00Z",
                 "pacienteId":"%s","version":2,"nivel":"CRITICO","prioridad":1,"slaMinutos":5,"estado":"REGISTRADO",
                 "escalado":true,"fechaRegistro":"2030-01-01T10:00:00Z","correlationId":"it"}"""
                .formatted(eventId, paciente);
        String registrado = escalado.replace("paciente_escalado", "paciente_registrado")
                .replace(eventId.toString(), UUID.randomUUID().toString());

        Properties p = new Properties();
        p.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        p.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        p.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        try (KafkaProducer<String, String> productor = new KafkaProducer<>(p)) {
            productor.send(new ProducerRecord<>(TOPIC, paciente.toString(), registrado)).get();
            productor.send(new ProducerRecord<>(TOPIC, paciente.toString(), escalado)).get();
            productor.send(new ProducerRecord<>(TOPIC, paciente.toString(), escalado)).get(); // reentrega
        }

        WebTestClient api = cliente.mutate().defaultHeader("X-API-Key", API_KEY).build();
        await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(500)).untilAsserted(() ->
                api.get().uri("/alertas?limite=50").exchange()
                        .expectStatus().isOk()
                        .expectBody()
                        .jsonPath("$[?(@.pacienteId == '%s')]".formatted(paciente)).exists()
                        .jsonPath("$.length()").isEqualTo(1)
                        .jsonPath("$[0].nivel").isEqualTo("CRITICO")
                        .jsonPath("$[0].minutosEspera").isEqualTo(6));

        // Tras unos segundos mas, la reentrega sigue sin duplicar
        Thread.sleep(2000);
        api.get().uri("/alertas").exchange().expectBody().jsonPath("$.length()").isEqualTo(1);
    }

    @Test
    @DisplayName("Las alertas exigen API key")
    void exigeApiKey() {
        cliente.get().uri("/alertas").exchange().expectStatus().isUnauthorized();
    }
}
