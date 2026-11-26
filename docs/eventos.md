# Contrato de eventos — topic `triaje.eventos`

| Aspecto | Decisión |
|---|---|
| Formato | JSON UTF-8 (`contentType=application/json`), `schemaVersion: 1` |
| Clave | `pacienteId` → todos los eventos de un paciente van a la misma partición (orden por paciente) |
| Headers | `tipo`, `eventId`, `schemaVersion`, `contentType` |
| Entrega | *At-least-once* (transactional outbox). Los consumidores deben ser idempotentes |
| Orden / duplicados | Cada evento lleva `version` (monótona por paciente). Un consumidor descarta todo evento con `version` ≤ a la ya aplicada |
| Estilo | *Event-carried state transfer*: cada evento trae el estado completo relevante del paciente, así un consumidor puede proyectar sin consultar al API de triage |
| Datos personales | **No** viajan nombre, edad, signos vitales ni queja (minimización, Ley 1581 de 2012). Solo `pacienteId` |
| Evolución | Cambios compatibles (agregar campos) mantienen `schemaVersion`. Cambios incompatibles: nueva versión y periodo de doble publicación |

## Tipos

| `tipo` | Cuándo | `estado` | `estadoAnterior` |
|---|---|---|---|
| `paciente_registrado` | RF-01 | `REGISTRADO` | `null` |
| `paciente_en_consulta` | RF-02 | `EN_CONSULTA` | `REGISTRADO` |
| `paciente_alta` | RF-02 | `ALTA` | `REGISTRADO` o `EN_CONSULTA` |
| `paciente_escalado` | RF-03 | `REGISTRADO` (con `escalado: true`) | `REGISTRADO` |

## Ejemplo

```json
{
  "eventId": "6a4f8f0e-3b1c-4e0e-9a62-1f6f5d1b2c11",
  "tipo": "paciente_escalado",
  "schemaVersion": 1,
  "ocurridoEn": "2026-11-25T15:06:00Z",
  "pacienteId": "2b0d3c55-8f43-4a8a-b0f6-0f6b9b0e7c21",
  "version": 2,
  "nivel": "CRITICO",
  "prioridad": 1,
  "slaMinutos": 5,
  "estado": "REGISTRADO",
  "estadoAnterior": "REGISTRADO",
  "escalado": true,
  "fechaRegistro": "2026-11-25T15:00:00Z",
  "correlationId": "escalamiento-automatico"
}
```

## Consumidores

| Servicio | Grupo | Uso |
|---|---|---|
| asistente-service | `asistente-estado-urgencias` | Proyección de pacientes activos por nivel en Redis (RF-04 B) |
| alertas-service | `alertas-notificador` | Alertas al equipo médico ante `paciente_escalado` (RF-06) |
