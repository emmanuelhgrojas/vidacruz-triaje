-- =============================================================================
-- Servicio de Triage - esquema inicial
-- =============================================================================

CREATE TABLE pacientes (
    id                   UUID PRIMARY KEY,
    nombre_completo      VARCHAR(100)  NOT NULL,
    edad                 INTEGER       NOT NULL CHECK (edad BETWEEN 0 AND 120),
    frecuencia_cardiaca  INTEGER       NOT NULL CHECK (frecuencia_cardiaca BETWEEN 20 AND 250),
    presion_sistolica    INTEGER       NOT NULL CHECK (presion_sistolica BETWEEN 60 AND 260),
    presion_diastolica   INTEGER       NOT NULL CHECK (presion_diastolica BETWEEN 30 AND 160),
    spo2                 INTEGER       NOT NULL CHECK (spo2 BETWEEN 70 AND 100),
    temperatura          NUMERIC(3, 1) NOT NULL CHECK (temperatura BETWEEN 34.0 AND 42.0),
    dolor                INTEGER       NOT NULL CHECK (dolor BETWEEN 0 AND 10),
    gcs                  INTEGER       NOT NULL CHECK (gcs BETWEEN 3 AND 15),
    queja_principal      VARCHAR(500)  NOT NULL,
    nivel                VARCHAR(20)   NOT NULL
        CHECK (nivel IN ('CRITICO', 'URGENTE', 'URGENTE_2', 'NO_URGENTE', 'NO_URGENTE_2')),
    sla_minutos          INTEGER       NOT NULL CHECK (sla_minutos >= 0),
    estado               VARCHAR(20)   NOT NULL CHECK (estado IN ('REGISTRADO', 'EN_CONSULTA', 'ALTA')),
    escalado             BOOLEAN       NOT NULL DEFAULT FALSE,
    fecha_registro       TIMESTAMPTZ   NOT NULL,
    fecha_estado         TIMESTAMPTZ   NOT NULL,
    fecha_escalado       TIMESTAMPTZ,
    version              BIGINT        NOT NULL,
    CONSTRAINT ck_presion_diastolica_menor CHECK (presion_diastolica < presion_sistolica),
    CONSTRAINT ck_flag_escalado CHECK (escalado = (fecha_escalado IS NOT NULL))
);

-- Rango de fechas del reporte (RF-05)
CREATE INDEX ix_pacientes_fecha_registro ON pacientes (fecha_registro);
-- Barrido del escalamiento (RF-03): indice parcial, solo pacientes candidatos
CREATE INDEX ix_pacientes_candidatos_escalamiento ON pacientes (fecha_registro)
    WHERE estado = 'REGISTRADO' AND escalado = FALSE;

-- -----------------------------------------------------------------------------
-- Auditoria clinica (RN-04): append-only
-- -----------------------------------------------------------------------------
CREATE TABLE auditoria (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    paciente_id      UUID         NOT NULL REFERENCES pacientes (id),
    ocurrido_en      TIMESTAMPTZ  NOT NULL,
    estado_anterior  VARCHAR(20),
    estado_nuevo     VARCHAR(20)  NOT NULL,
    tipo_evento      VARCHAR(40)  NOT NULL,
    detalle          VARCHAR(500),
    correlation_id   VARCHAR(64)
);

-- Primera entrada a consulta por paciente (subconsulta correlacionada del reporte)
CREATE INDEX ix_auditoria_paciente_estado ON auditoria (paciente_id, estado_nuevo, ocurrido_en);

-- Defensa en profundidad para RN-03: como maximo un escalamiento auditado por paciente
CREATE UNIQUE INDEX ux_auditoria_un_escalamiento ON auditoria (paciente_id)
    WHERE tipo_evento = 'PACIENTE_ESCALADO';

-- La auditoria no puede modificarse ni borrarse, ni siquiera por SQL directo
CREATE FUNCTION fn_auditoria_inmutable() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'La auditoria clinica es inmutable (operacion % rechazada)', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_auditoria_sin_update_delete
    BEFORE UPDATE OR DELETE ON auditoria
    FOR EACH ROW EXECUTE FUNCTION fn_auditoria_inmutable();

CREATE TRIGGER trg_auditoria_sin_truncate
    BEFORE TRUNCATE ON auditoria
    FOR EACH STATEMENT EXECUTE FUNCTION fn_auditoria_inmutable();

-- -----------------------------------------------------------------------------
-- Transactional outbox (entrega at-least-once a Kafka)
-- -----------------------------------------------------------------------------
CREATE TABLE outbox_eventos (
    seq           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id      UUID         NOT NULL UNIQUE,
    aggregate_id  UUID         NOT NULL,
    tipo          VARCHAR(40)  NOT NULL,
    payload       JSONB        NOT NULL,
    creado_en     TIMESTAMPTZ  NOT NULL,
    publicado_en  TIMESTAMPTZ
);

CREATE INDEX ix_outbox_pendientes ON outbox_eventos (seq) WHERE publicado_en IS NULL;
