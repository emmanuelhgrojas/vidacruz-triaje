# ADR-0005 — Alertas de escalamiento al equipo médico (RF-06)

- **Estado:** aceptada

## Contexto
RF-06 pide alertar al equipo médico cuando un paciente es escalado, sin especificar canal ni tecnología.

## Supuestos
- El equipo médico trabaja con **Microsoft 365** (lo habitual en grupos hospitalarios en Colombia) y en
  cada sala de urgencias hay **pantallas/tableros** en la estación de enfermería.
- La alerta debe llegar en segundos, **no duplicarse** y no perderse si un canal falla.
- El canal de chat no es un sistema clínico: la alerta **no** lleva datos personales (solo id, nivel,
  SLA, minutos de espera y enlace al detalle en triage).

## Decisión
Nuevo **alertas-service** que consume `paciente_escalado` (grupo `alertas-notificador`) y ofrece:

| Canal | Para qué | Tecnología |
|---|---|---|
| **Push a chat** | Llegar al médico de turno esté donde esté | Webhook de **Microsoft Teams** (Workflows, Adaptive Card) o **Slack** (`ALERTAS_WEBHOOK_FORMATO`) con timeout, reintentos con backoff (solo 5xx/429/red) y circuit breaker |
| **Tiempo real en tableros** | Pantallas de la estación de enfermería | **Server-Sent Events** `GET /alertas/stream` (HTTP simple, reconexión nativa del navegador, atraviesa ingress), con *keep-alive* |
| **Historial** | Quien se conecta tarde / auditoría operativa | `GET /alertas` desde Redis (últimas 500) |

- **Exactamente una alerta por escalamiento:** script Lua atómico `SET NX` por `eventId` + `LPUSH`; las
  reentregas de Kafka no duplican.
- **Varias réplicas:** el consumo Kafka es de grupo compartido (procesa una vez) y la difusión a los
  clientes SSE de todas las réplicas usa **Redis Pub/Sub**.

## Alternativas descartadas
- **SMS / llamada (Twilio):** costo por mensaje y proveedor adicional; candidato a canal de segundo nivel
  si una alerta CRÍTICA no se atiende en N minutos (fuera de alcance).
- **Email:** latencia inaceptable para un SLA de 5 minutos.
- **WebSockets:** bidireccional innecesario; SSE es más simple para *fan-out*.
- **Notificar desde triage:** acoplaría el API transaccional a canales externos.

## Consecuencias / evolución
- Si el webhook falla, la alerta igual queda en historial y SSE (no se pierde) y se cuenta en
  `alertas.webhook{resultado="fallida"}`.
- Pendiente: acuse de recibo (`POST /alertas/{id}/reconocer`) y re-escalamiento si nadie la atiende.
