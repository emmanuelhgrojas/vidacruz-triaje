package co.vidacruz.triage.infrastructure.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import co.vidacruz.triage.application.port.PacienteRepository;
import co.vidacruz.triage.domain.EstadoPaciente;
import co.vidacruz.triage.domain.NivelTriaje;
import co.vidacruz.triage.domain.Paciente;
import co.vidacruz.triage.domain.SignosVitales;
import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
class PacienteR2dbcRepository implements PacienteRepository {

    static final String COLUMNAS = """
            id, nombre_completo, edad, frecuencia_cardiaca, presion_sistolica, presion_diastolica, spo2,
            temperatura, dolor, gcs, queja_principal, nivel, sla_minutos, estado, escalado,
            fecha_registro, fecha_estado, fecha_escalado, version""";

    private final DatabaseClient db;

    PacienteR2dbcRepository(DatabaseClient db) {
        this.db = db;
    }

    @Override
    public Mono<Paciente> guardarNuevo(Paciente p) {
        SignosVitales s = p.signos();
        return db.sql("""
                        INSERT INTO pacientes (id, nombre_completo, edad, frecuencia_cardiaca, presion_sistolica,
                            presion_diastolica, spo2, temperatura, dolor, gcs, queja_principal, nivel, sla_minutos,
                            estado, escalado, fecha_registro, fecha_estado, version)
                        VALUES (:id, :nombre, :edad, :fc, :pas, :pad, :spo2, :temperatura, :dolor, :gcs, :queja,
                            :nivel, :sla, :estado, FALSE, :fechaRegistro, :fechaEstado, :version)
                        """)
                .bind("id", p.id())
                .bind("nombre", p.nombreCompleto())
                .bind("edad", p.edad())
                .bind("fc", s.frecuenciaCardiaca())
                .bind("pas", s.presionSistolica())
                .bind("pad", s.presionDiastolica())
                .bind("spo2", s.spo2())
                .bind("temperatura", BigDecimal.valueOf(s.temperatura()))
                .bind("dolor", s.dolor())
                .bind("gcs", s.gcs())
                .bind("queja", p.quejaPrincipal())
                .bind("nivel", p.nivel().name())
                .bind("sla", p.slaMinutos())
                .bind("estado", p.estado().name())
                .bind("fechaRegistro", aOffset(p.fechaRegistro()))
                .bind("fechaEstado", aOffset(p.fechaEstado()))
                .bind("version", p.version())
                .fetch().rowsUpdated()
                .thenReturn(p);
    }

    @Override
    public Mono<Paciente> buscarPorId(UUID id) {
        return db.sql("SELECT " + COLUMNAS + " FROM pacientes WHERE id = :id")
                .bind("id", id)
                .map(PacienteR2dbcRepository::mapear)
                .one();
    }

    @Override
    public Mono<Paciente> actualizarEstado(UUID id, EstadoPaciente esperado, EstadoPaciente nuevo, Instant ahora) {
        return db.sql("""
                        UPDATE pacientes
                           SET estado = :nuevo, fecha_estado = :ahora, version = version + 1
                         WHERE id = :id AND estado = :esperado
                        RETURNING """ + " " + COLUMNAS)
                .bind("nuevo", nuevo.name())
                .bind("ahora", aOffset(ahora))
                .bind("id", id)
                .bind("esperado", esperado.name())
                .map(PacienteR2dbcRepository::mapear)
                .one();
    }

    @Override
    public Flux<Paciente> escalarVencidos(Instant ahora, int lote) {
        // FOR UPDATE SKIP LOCKED: varias replicas pueden barrer en paralelo sin bloquearse ni duplicar.
        // La condicion se repite en el UPDATE externo para que sea atomica respecto a transiciones concurrentes.
        return db.sql("""
                        UPDATE pacientes p
                           SET escalado = TRUE, fecha_escalado = :ahora, version = p.version + 1
                         WHERE p.id IN (
                                 SELECT c.id
                                   FROM pacientes c
                                  WHERE c.estado = 'REGISTRADO'
                                    AND c.escalado = FALSE
                                    AND c.fecha_registro + make_interval(mins => c.sla_minutos) < :ahora
                                  ORDER BY c.fecha_registro
                                  LIMIT :lote
                                  FOR UPDATE SKIP LOCKED)
                           AND p.estado = 'REGISTRADO'
                           AND p.escalado = FALSE
                        RETURNING """ + " " + COLUMNAS)
                .bind("ahora", aOffset(ahora))
                .bind("lote", lote)
                .map(PacienteR2dbcRepository::mapear)
                .all();
    }

    static Paciente mapear(Readable r) {
        SignosVitales signos = new SignosVitales(
                r.get("frecuencia_cardiaca", Integer.class),
                r.get("presion_sistolica", Integer.class),
                r.get("presion_diastolica", Integer.class),
                r.get("spo2", Integer.class),
                r.get("temperatura", BigDecimal.class).doubleValue(),
                r.get("dolor", Integer.class),
                r.get("gcs", Integer.class));
        return new Paciente(
                r.get("id", UUID.class),
                r.get("nombre_completo", String.class),
                r.get("edad", Integer.class),
                signos,
                r.get("queja_principal", String.class),
                NivelTriaje.valueOf(r.get("nivel", String.class)),
                r.get("sla_minutos", Integer.class),
                EstadoPaciente.valueOf(r.get("estado", String.class)),
                Boolean.TRUE.equals(r.get("escalado", Boolean.class)),
                instante(r.get("fecha_registro", OffsetDateTime.class)),
                instante(r.get("fecha_estado", OffsetDateTime.class)),
                instante(r.get("fecha_escalado", OffsetDateTime.class)),
                r.get("version", Long.class));
    }

    static OffsetDateTime aOffset(Instant instante) {
        return instante.atOffset(ZoneOffset.UTC);
    }

    static Instant instante(OffsetDateTime fecha) {
        return fecha != null ? fecha.toInstant() : null;
    }
}
