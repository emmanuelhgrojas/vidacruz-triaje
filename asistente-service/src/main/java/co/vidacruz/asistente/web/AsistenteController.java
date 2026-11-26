package co.vidacruz.asistente.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import co.vidacruz.asistente.application.ConsultaClinicaService;
import co.vidacruz.asistente.domain.RespuestaConsulta;
import co.vidacruz.asistente.urgencias.EstadoUrgencias;
import co.vidacruz.asistente.urgencias.VistaUrgenciasRedis;
import jakarta.validation.Valid;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/asistente")
public class AsistenteController {

    private final ConsultaClinicaService consultas;
    private final VistaUrgenciasRedis vista;

    public AsistenteController(ConsultaClinicaService consultas, VistaUrgenciasRedis vista) {
        this.consultas = consultas;
        this.vista = vista;
    }

    /** RF-04 parte A */
    @PostMapping("/consulta")
    public Mono<RespuestaConsulta> consultar(@Valid @RequestBody ConsultaRequest request) {
        return consultas.consultar(request.pregunta().strip());
    }

    /** RF-04 parte B */
    @GetMapping("/estado-urgencias")
    public Mono<EstadoUrgencias> estadoUrgencias() {
        return vista.consultar();
    }
}
