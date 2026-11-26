package co.vidacruz.triage.application;

import co.vidacruz.triage.domain.SignosVitales;

public record NuevoPaciente(String nombreCompleto, int edad, SignosVitales signos, String quejaPrincipal) {
}
