package co.vidacruz.triage.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ClasificadorTriajeTest {

    private final ClasificadorTriaje clasificador = new ClasificadorTriaje();

    @DisplayName("Pacientes de referencia E1-E6 del enunciado")
    @ParameterizedTest(name = "{0} -> {9}")
    @CsvSource(delimiter = '|', textBlock = """
            E1 | 130 | 180 | 110 | 97 | 36.8 | 8 | 15 | Dolor toracico           | CRITICO
            E2 |  95 | 150 |  95 | 91 | 37.0 | 4 | 15 | Dificultad para respirar | URGENTE
            E3 |  88 | 130 |  85 | 98 | 38.2 | 6 | 15 | Fiebre                   | URGENTE_2
            E4 |  72 | 120 |  80 | 99 | 36.5 | 2 | 15 | Herida por cortar        | NO_URGENTE
            E5 |  70 | 115 |  75 | 99 | 36.4 | 0 | 15 | Renovación de recetario  | NO_URGENTE_2
            E6 |  35 |  80 |  50 | 85 | 35.9 | 0 |  6 | Inconsciente             | CRITICO
            """)
    void clasificaPacientesDeReferencia(String caso, int fc, int pas, int pad, int spo2, double temp, int dolor,
                                        int gcs, String queja, NivelTriaje esperado) {
        var signos = new SignosVitales(fc, pas, pad, spo2, temp, dolor, gcs);
        assertThat(clasificador.clasificar(signos, queja)).as(caso).isEqualTo(esperado);
    }

    @DisplayName("Limites exactos de cada condicion")
    @ParameterizedTest(name = "[{index}] {8}")
    @CsvSource(delimiter = '|', textBlock = """
             39 | 120 | 80 | 98 | 36.5 | 0 | 15 | CRITICO    | FC 39 (< 40)
             40 | 120 | 80 | 98 | 36.5 | 0 | 15 | NO_URGENTE | FC 40 normal
            121 | 120 | 80 | 98 | 36.5 | 0 | 15 | CRITICO    | FC 121 (> 120)
            120 | 120 | 80 | 98 | 36.5 | 0 | 15 | URGENTE_2  | FC 120 (90..120)
             90 | 120 | 80 | 98 | 36.5 | 0 | 15 | URGENTE_2  | FC 90
             89 | 120 | 80 | 98 | 36.5 | 0 | 15 | NO_URGENTE | FC 89
             70 | 120 | 80 | 89 | 36.5 | 0 | 15 | CRITICO    | SpO2 89
             70 | 120 | 80 | 90 | 36.5 | 0 | 15 | URGENTE    | SpO2 90
             70 | 120 | 80 | 93 | 36.5 | 0 | 15 | URGENTE    | SpO2 93
             70 | 120 | 80 | 94 | 36.5 | 0 | 15 | NO_URGENTE | SpO2 94
             70 |  89 | 60 | 98 | 36.5 | 0 | 15 | CRITICO    | PAS 89
             70 |  90 | 60 | 98 | 36.5 | 0 | 15 | URGENTE    | PAS 90
             70 | 100 | 60 | 98 | 36.5 | 0 | 15 | URGENTE    | PAS 100
             70 | 101 | 60 | 98 | 36.5 | 0 | 15 | NO_URGENTE | PAS 101
             70 | 120 | 80 | 98 | 38.5 | 0 | 15 | URGENTE    | Temp 38.5
             70 | 120 | 80 | 98 | 38.4 | 0 | 15 | URGENTE_2  | Temp 38.4
             70 | 120 | 80 | 98 | 38.0 | 0 | 15 | URGENTE_2  | Temp 38.0
             70 | 120 | 80 | 98 | 37.9 | 0 | 15 | NO_URGENTE | Temp 37.9
             70 | 120 | 80 | 98 | 36.5 | 0 |  8 | CRITICO    | GCS 8
             70 | 120 | 80 | 98 | 36.5 | 0 |  9 | URGENTE    | GCS 9
             70 | 120 | 80 | 98 | 36.5 | 0 | 13 | URGENTE    | GCS 13
             70 | 120 | 80 | 98 | 36.5 | 0 | 14 | NO_URGENTE | GCS 14
             70 | 120 | 80 | 98 | 36.5 | 7 | 15 | URGENTE_2  | Dolor 7
             70 | 120 | 80 | 98 | 36.5 | 6 | 15 | NO_URGENTE | Dolor 6
            """)
    void respetaLosLimites(int fc, int pas, int pad, int spo2, double temp, int dolor, int gcs,
                           NivelTriaje esperado, String descripcion) {
        var signos = new SignosVitales(fc, pas, pad, spo2, temp, dolor, gcs);
        assertThat(clasificador.clasificar(signos, "Consulta general")).as(descripcion).isEqualTo(esperado);
    }

    @Test
    @DisplayName("Si aplican condiciones de varios niveles rige el mas grave")
    void rigeElNivelMasGrave() {
        // dolor 9 (nivel 3) + SpO2 92 (nivel 2) + FC 125 (nivel 1)
        var signos = new SignosVitales(125, 130, 80, 92, 38.1, 9, 15);
        assertThat(clasificador.clasificar(signos, "Dolor")).isEqualTo(NivelTriaje.CRITICO);
    }

    @Test
    @DisplayName("Una queja administrativa no baja la prioridad de un paciente con signos alterados")
    void quejaAdministrativaNoAplicaSiHaySignosAlterados() {
        var signos = new SignosVitales(70, 120, 80, 92, 36.5, 0, 15);
        assertThat(clasificador.clasificar(signos, "Vacunación")).isEqualTo(NivelTriaje.URGENTE);
    }

    @ParameterizedTest
    @CsvSource({"documentos", "Recolección de resultados", "RENOVACION DE RECETARIO", "vacunacion",
            "Seguimiento post-operatorio", "  renovación   de recetario  "})
    @DisplayName("Quejas administrativas: sin importar tildes, mayusculas ni espacios")
    void detectaQuejasAdministrativas(String queja) {
        var normales = new SignosVitales(70, 120, 80, 98, 36.5, 0, 15);
        assertThat(clasificador.clasificar(normales, queja)).isEqualTo(NivelTriaje.NO_URGENTE_2);
    }
}
