package co.vidacruz.triage.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class EstadoPacienteTest {

    @ParameterizedTest(name = "{0} -> {1} permitido={2}")
    @CsvSource({
            "REGISTRADO, EN_CONSULTA, true",
            "REGISTRADO, ALTA, true",
            "EN_CONSULTA, ALTA, true",
            "REGISTRADO, REGISTRADO, false",
            "EN_CONSULTA, REGISTRADO, false",
            "EN_CONSULTA, EN_CONSULTA, false",
            "ALTA, EN_CONSULTA, false",
            "ALTA, REGISTRADO, false",
            "ALTA, ALTA, false"})
    void validaTransiciones(EstadoPaciente desde, EstadoPaciente hacia, boolean permitido) {
        assertThat(desde.puedeTransicionarA(hacia)).isEqualTo(permitido);
    }
}
