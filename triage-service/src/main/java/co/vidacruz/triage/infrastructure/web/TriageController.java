package co.vidacruz.triage.infrastructure.web;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import co.vidacruz.triage.application.NuevoPaciente;
import co.vidacruz.triage.application.ReporteOperacionService;
import co.vidacruz.triage.application.TriageService;
import co.vidacruz.triage.domain.SignosVitales;
import co.vidacruz.triage.infrastructure.web.Respuestas.AuditoriaResponse;
import co.vidacruz.triage.infrastructure.web.Respuestas.FilaReporteResponse;
import co.vidacruz.triage.infrastructure.web.Respuestas.PacienteDetalleResponse;
import co.vidacruz.triage.infrastructure.web.Respuestas.RegistroPacienteResponse;
import co.vidacruz.triage.infrastructure.web.Respuestas.ReporteOperacionResponse;
import jakarta.validation.Valid;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/triage")
public class TriageController {

    private final TriageService triage;
    private final ReporteOperacionService reportes;

    public TriageController(TriageService triage, ReporteOperacionService reportes) {
        this.triage = triage;
        this.reportes = reportes;
    }

    /** RF-01 */
    @PostMapping("/pacientes")
    public Mono<ResponseEntity<RegistroPacienteResponse>> registrar(@Valid @RequestBody RegistroPacienteRequest r) {
        var signos = new SignosVitales(r.frecuenciaCardiaca(), r.presionSistolica(), r.presionDiastolica(), r.spo2(),
                r.temperatura(), r.dolor(), r.gcs());
        return triage.registrar(new NuevoPaciente(r.nombreCompleto(), r.edad(), signos, r.quejaPrincipal()))
                .map(p -> ResponseEntity.created(URI.create("/triage/pacientes/" + p.id()))
                        .body(RegistroPacienteResponse.de(p)));
    }

    /** RF-02 */
    @PatchMapping("/pacientes/{id}/estado")
    public Mono<PacienteDetalleResponse> cambiarEstado(@PathVariable UUID id,
                                                       @Valid @RequestBody CambioEstadoRequest request) {
        return triage.cambiarEstado(id, request.estado())
                .map(p -> PacienteDetalleResponse.de(p, triage.ahora()));
    }

    /** RF-02 */
    @GetMapping("/pacientes/{id}")
    public Mono<PacienteDetalleResponse> obtener(@PathVariable UUID id) {
        return triage.obtener(id).map(p -> PacienteDetalleResponse.de(p, triage.ahora()));
    }

    /** RN-04: consulta de la auditoria (solo lectura; no existe endpoint de borrado). */
    @GetMapping("/pacientes/{id}/auditoria")
    public Flux<AuditoriaResponse> auditoria(@PathVariable UUID id) {
        return triage.auditoria(id).map(AuditoriaResponse::de);
    }

    /** RF-05 */
    @GetMapping("/reportes/operacion")
    public Mono<ReporteOperacionResponse> reporte(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime desde,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime hasta) {
        return reportes.reporte(desde.toInstant(), hasta.toInstant())
                .map(FilaReporteResponse::de)
                .collectList()
                .map(filas -> new ReporteOperacionResponse(desde.toInstant(), hasta.toInstant(), "UTC",
                        "nearest-rank sobre pacientes que entraron a consulta", filas));
    }
}
