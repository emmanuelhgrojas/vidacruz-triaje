# ADR-0004 — Anti-alucinación (RN-05) y modo degradado del asistente

- **Estado:** aceptada

## Contexto
En contexto clínico una respuesta inventada es más peligrosa que ninguna respuesta. Además el proveedor
de LLM puede fallar, ser lento o estar sin credenciales.

## Decisión: defensa en capas, *fail-closed*
1. **Sin fragmentos relevantes ⇒ no se llama al LLM.** La respuesta es exclusivamente el aviso
   "No existe un protocolo disponible…" (`tipo: SIN_PROTOCOLO`).
2. **Prompt restringido:** solo los fragmentos recuperados, temperatura 0, pregunta delimitada con
   `<pregunta>` (mitiga *prompt injection*) y salida JSON estructurada.
3. **Validación de citas:** al menos una; cada cita debe existir en el corpus **y** estar entre los
   fragmentos recuperados para esa pregunta. Se normalizan mayúsculas/tildes a la forma canónica.
4. **Verificación de fundamentación:** ≥ 50 % de los términos de contenido de la respuesta deben aparecer
   en las secciones citadas (o en la pregunta). Detecta fármacos/dosis inventados con cita válida.
5. Si 3 o 4 fallan, **no se entrega contenido generado**: `tipo: NO_VERIFICABLE` con aviso y la lista
   `protocolosRelacionados` para que el médico vaya al documento original.

## Decisión: modo degradado
- `ClienteLlmResiliente`: **timeout** + **circuit breaker Resilience4j** (`llm`: ventana 10, 50 % de fallas,
  30 s abierto, half-open automático) + métrica `asistente.llm.latencia`.
- Ante falla/timeout/circuito abierto: **HTTP 503** RFC 7807 con `modo: DEGRADADO`, `Retry-After: 30`,
  mensaje claro y `protocolosRelacionados` (la recuperación es local y sigue funcionando).
- El circuito abierto **no** saca al pod de *readiness*: el servicio sigue sirviendo la vista de urgencias
  y las respuestas "sin protocolo".
- `spring.ai.retry.max-attempts=1`: la política de resiliencia vive en un único lugar.
- Sin `LLM_API_KEY` el servicio arranca igual (placeholder) y opera en modo degradado.

## Consecuencias
- Puede haber falsos "no verificable" con paráfrasis muy libres del LLM; el umbral es configurable y se
  prefiere ese error al contrario.
- Triage no depende del asistente en ningún punto (solo comparten el topic).
