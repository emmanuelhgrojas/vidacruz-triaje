package co.vidacruz.triage.application;

import java.time.Duration;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import co.vidacruz.triage.domain.ClasificadorTriaje;
import co.vidacruz.triage.domain.NivelTriaje;

/**
 * Parametros operativos configurables (RF-03): SLA por nivel, intervalo del escalamiento y del
 * relay del outbox. Ej.: {@code TRIAGE_SLA_MINUTOS_CRITICO=1} para probar escalamientos rapido.
 */
@ConfigurationProperties("triage")
public record TriageProperties(
        Map<NivelTriaje, Integer> slaMinutos,
        List<String> quejasAdministrativas,
        @DefaultValue Escalamiento escalamiento,
        @DefaultValue Outbox outbox) {

    public TriageProperties {
        Map<NivelTriaje, Integer> sla = new EnumMap<>(NivelTriaje.class);
        sla.putAll(Map.of(NivelTriaje.CRITICO, 5, NivelTriaje.URGENTE, 10, NivelTriaje.URGENTE_2, 30,
                NivelTriaje.NO_URGENTE, 60, NivelTriaje.NO_URGENTE_2, 120));
        if (slaMinutos != null) {
            sla.putAll(slaMinutos);
        }
        sla.forEach((nivel, minutos) -> {
            if (minutos == null || minutos < 0) {
                throw new IllegalArgumentException("SLA invalido para " + nivel + ": " + minutos);
            }
        });
        slaMinutos = Map.copyOf(sla);
        quejasAdministrativas = quejasAdministrativas == null || quejasAdministrativas.isEmpty()
                ? ClasificadorTriaje.QUEJAS_ADMINISTRATIVAS_POR_DEFECTO
                : List.copyOf(quejasAdministrativas);
    }

    public int slaPara(NivelTriaje nivel) {
        return slaMinutos.get(nivel);
    }

    public record Escalamiento(
            @DefaultValue("true") boolean habilitado,
            @DefaultValue("30s") Duration intervalo,
            @DefaultValue("200") int lote) {
    }

    public record Outbox(
            @DefaultValue("true") boolean habilitado,
            @DefaultValue("500ms") Duration intervalo,
            @DefaultValue("100") int lote) {
    }
}
