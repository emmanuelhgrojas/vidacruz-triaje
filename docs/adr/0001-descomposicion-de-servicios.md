# ADR-0001 — Descomposición en tres microservicios y arquitectura interna

- **Estado:** aceptada
- **Fecha:** 2026-11-25

## Contexto
El enunciado exige como mínimo dos microservicios reactivos (Triage y Asistente Clínico) y deja abierta
una descomposición adicional. Además pide que triage nunca dependa de la disponibilidad del asistente, y
deja abierto el canal de alertas de escalamiento (RF-06).

## Decisión
1. **triage-service** — dueño del dato clínico (PostgreSQL/R2DBC). Registro, clasificación (RN-01), flujo de
   estados, auditoría, monitor de SLA, reporte. Publica eventos vía *outbox*.
2. **asistente-service** — RAG sobre protocolos + proyección del estado de urgencias en Redis. No llama a triage.
3. **alertas-service** — notificación al equipo médico ante `paciente_escalado` (RF-06, ver ADR-0005).
4. **platform-commons** — librería (no servicio) con auto-configuración transversal: autenticación por API
   key, correlación, errores RFC 7807 y propiedades de Kafka. No contiene dominio.

Cada servicio usa **arquitectura hexagonal pragmática** (dominio puro → aplicación con puertos →
infraestructura con adaptadores web/persistencia/mensajería). El dominio de triage (`ClasificadorTriaje`,
`EstadoPaciente`) no depende de Spring y se prueba con tests unitarios puros.

## Justificación del tercer servicio
- **Ciclo de vida y riesgo distintos:** las alertas integran canales externos (Teams/Slack) cuya falla o
  latencia no debe afectar ni al registro de pacientes ni al asistente.
- **Escalado distinto:** las conexiones SSE de las pantallas de enfermería son largas; aislarlas evita
  consumir recursos del API transaccional.
- **Bajo acoplamiento:** solo depende del contrato de eventos (docs/eventos.md).
- **Costo:** un servicio pequeño más; aceptado frente al beneficio de aislamiento de fallas.

## Consecuencias
- Comunicación entre servicios exclusivamente asíncrona por Kafka: triage sigue operando aunque asistente,
  alertas o incluso Kafka estén caídos (los eventos esperan en el outbox).
- Consistencia eventual en la vista de urgencias y las alertas (segundos).
