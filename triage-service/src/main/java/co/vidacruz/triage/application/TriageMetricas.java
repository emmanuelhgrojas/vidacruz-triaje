package co.vidacruz.triage.application;

import org.springframework.stereotype.Component;

import co.vidacruz.triage.domain.EstadoPaciente;
import co.vidacruz.triage.domain.NivelTriaje;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/** Metricas de negocio (Micrometer -> /actuator/prometheus). */
@Component
public class TriageMetricas {

    private final MeterRegistry registry;

    public TriageMetricas(MeterRegistry registry) {
        this.registry = registry;
        for (NivelTriaje nivel : NivelTriaje.values()) {
            // Pre-registro para que las series existan en cero desde el arranque
            contadorClasificacion(nivel);
            contadorEscalamiento(nivel);
        }
    }

    public void clasificado(NivelTriaje nivel) {
        contadorClasificacion(nivel).increment();
    }

    public void escalado(NivelTriaje nivel) {
        contadorEscalamiento(nivel).increment();
    }

    public void transicion(EstadoPaciente desde, EstadoPaciente hacia) {
        Counter.builder("triage.transiciones")
                .description("Transiciones de estado clinico")
                .tag("desde", desde.name()).tag("hacia", hacia.name())
                .register(registry).increment();
    }

    private Counter contadorClasificacion(NivelTriaje nivel) {
        return Counter.builder("triage.clasificaciones")
                .description("Pacientes clasificados por nivel de triaje")
                .tag("nivel", nivel.name())
                .register(registry);
    }

    private Counter contadorEscalamiento(NivelTriaje nivel) {
        return Counter.builder("triage.escalamientos")
                .description("Pacientes escalados por superar el SLA")
                .tag("nivel", nivel.name())
                .register(registry);
    }
}
