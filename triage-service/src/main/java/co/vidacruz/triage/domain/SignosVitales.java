package co.vidacruz.triage.domain;

/**
 * Signos vitales tomados en la recepcion. Los rangos se validan en el borde (API); el dominio asume
 * datos ya validados.
 */
public record SignosVitales(
        int frecuenciaCardiaca,
        int presionSistolica,
        int presionDiastolica,
        int spo2,
        double temperatura,
        int dolor,
        int gcs) {
}
