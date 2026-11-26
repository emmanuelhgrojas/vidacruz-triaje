# ADR-0002 — Transactional outbox y formato de mensajes JSON

- **Estado:** aceptada

## Contexto
Cada cambio clínico debe quedar en la base de datos, en la auditoría **y** publicado en Kafka. Publicar
directamente desde el caso de uso crea el problema de *dual write*: si Kafka falla después del commit (o el
commit falla después de publicar) el sistema queda inconsistente, y el API de triage pasaría a depender de
la disponibilidad de Kafka.

## Decisión
- **Transactional outbox:** en la misma transacción R2DBC se escriben el paciente, la entrada de auditoría y
  el evento en `outbox_eventos`.
- Un **relay reactivo** (`Flux.interval` + `concatMap` + `onBackpressureDrop`) toma lotes con
  `SELECT ... FOR UPDATE SKIP LOCKED` (seguro con varias réplicas), los envía con reactor-kafka
  (`acks=all`, productor idempotente cuando el broker lo soporta) y marca como publicados solo los
  confirmados. Si algo falla, la transacción se revierte y el lote se reintenta: **at-least-once**.
- **Formato JSON** con `schemaVersion`, clave `pacienteId` y `version` por paciente (ver docs/eventos.md).
  Se eligió JSON sobre Avro por simplicidad operativa (sin Schema Registry, compatible directo con Azure
  Event Hubs) y legibilidad para auditoría; el contrato se documenta y los consumidores son *tolerant readers*.

## Consecuencias
- Los consumidores deben ser idempotentes: se resuelve con la `version` (asistente) y el `eventId` (alertas).
- Con varias réplicas del relay puede haber reordenamiento entre lotes; la `version` lo neutraliza.
- La tabla de outbox crece: en producción se agrega una purga de publicados con más de N días.
- Si se requiere evolución de esquema con validación fuerte, migrar a Avro + Schema Registry
  (Azure Schema Registry en Event Hubs) es directo porque el evento ya es un record tipado.
