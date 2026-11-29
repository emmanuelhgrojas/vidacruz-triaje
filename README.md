# VidaCruz — Triaje digital con asistente clínico

Backend reactivo (Java 21 · Spring Boot 3.4 · WebFlux · Reactor · R2DBC · Kafka · Redis · Spring AI ·
Resilience4j) para el triaje de las salas de urgencias de VidaCruz.

| Servicio | Puerto | Responsabilidad |
|---|---|---|
| **triage-service** | 8081 | Registro y clasificación automática (RN-01), flujo de estados, auditoría inmutable, monitor de SLA con escalamiento, reporte de operación (SQL avanzado) |
| **asistente-service** | 8082 | Consulta de protocolos clínicos con RAG y anti-alucinación; estado de urgencias en tiempo real proyectado desde Kafka |
| **alertas-service** | 8083 | RF-06: alertas de escalamiento al equipo médico (Teams/Slack + SSE + historial) |

## Ejecución local — un solo comando

Requisitos: Docker con Compose v2.

```bash
./run.sh
```

El script genera `.env` con contraseñas y API key **aleatorias** (no hay credenciales en el repositorio),
construye las imágenes y levanta PostgreSQL, Kafka (KRaft), Redis, Jaeger y los tres servicios; al final
imprime la API key. Opcional: exportar `LLM_API_KEY=...` antes (o editar `.env`) para habilitar el LLM;
sin ella el asistente arranca en **modo degradado** (ver ADR-0004).

```bash
API_KEY=$(grep ^API_KEY= .env | cut -d= -f2)
curl -s -X POST localhost:8081/triage/pacientes -H "X-API-Key: $API_KEY" -H 'Content-Type: application/json' \
  -d '{"nombreCompleto":"Paciente E1","edad":54,"frecuenciaCardiaca":130,"presionSistolica":180,
       "presionDiastolica":110,"spo2":97,"temperatura":36.8,"dolor":8,"gcs":15,"quejaPrincipal":"Dolor torácico"}'
# {"id":"...","nivel":"CRITICO","prioridad":1,"slaMinutos":5,"estado":"REGISTRADO","fechaRegistro":"..."}

curl -N -H "X-API-Key: $API_KEY" localhost:8083/alertas/stream   # ver la alerta cuando venza el SLA
```

`requests.http` contiene todas las llamadas de ejemplo. Para ver un escalamiento rápido:
`TRIAGE_SLA_CRITICO=1 ./run.sh` (los SLA y el intervalo del monitor son configurables).

## Arquitectura

```mermaid
flowchart LR
    subgraph Clientes
      R[Recepción / enfermería]
      M[Médicos]
      T[Tableros de estación]
    end

    subgraph triage-service
      TA[API WebFlux] --> TS[Casos de uso<br/>RN-01..RN-04]
      TS -->|1 transacción R2DBC| PG[(PostgreSQL<br/>pacientes · auditoría · outbox)]
      MON[Monitor SLA<br/>Flux.interval] --> PG
      REL[Relay outbox<br/>SKIP LOCKED] --> PG
    end

    REL -->|paciente_*  key=pacienteId| K{{Kafka<br/>triaje.eventos}}

    subgraph asistente-service
      AA[API WebFlux] --> RAG[RAG: recuperación TF-IDF<br/>SimpleVectorStore]
      RAG --> V[Validación RN-05<br/>citas + fundamentación]
      AA --> LLM[Cliente LLM<br/>timeout + circuit breaker]
      C1[Consumidor reactor-kafka] --> RD1[(Redis<br/>vista urgencias · Lua)]
      AA --> RD1
    end

    subgraph alertas-service
      C2[Consumidor reactor-kafka] --> RD2[(Redis<br/>historial · dedupe · Pub/Sub)]
      C2 --> WH[Webhook Teams/Slack]
      RD2 --> SSE[SSE /alertas/stream]
    end

    K --> C1
    K --> C2
    LLM -.-> P[(Proveedor LLM<br/>OpenAI / Azure OpenAI)]
    R --> TA
    M --> AA
    T --> SSE
    WH -.-> CH[Canal del equipo médico]
```

**Principios aplicados**

- **Reactivo de punta a punta:** WebFlux + R2DBC + reactor-kafka + Redis reactivo; la llamada al LLM usa
  streaming (WebClient). Lo único CPU-bound (búsqueda vectorial) corre en `boundedElastic`. Flyway (JDBC)
  solo se ejecuta al arrancar, fuera del event loop.
- **Backpressure explícita:** `Flux.interval` + `onBackpressureDrop` + `concatMap(…, 1)` en procesos
  periódicos; `concatMap` en consumidores Kafka (el *poll* se regula por demanda); `directBestEffort` en SSE.
- **Hexagonal pragmática:** dominio sin Spring (`ClasificadorTriaje`, `EstadoPaciente`), puertos en
  `application.port`, adaptadores en `infrastructure`.
- **Desacople total:** triage no conoce a los otros servicios; funciona aunque Kafka, asistente o alertas
  estén caídos (eventos esperan en el outbox).

## Tecnologías

| Capa | Tecnología |
|---|---|
| Lenguaje / framework | Java 21, Spring Boot 3.4, Spring WebFlux, Project Reactor |
| Persistencia | PostgreSQL 16 con R2DBC (reactivo); Flyway para migraciones |
| Mensajería | Apache Kafka con reactor-kafka; en Azure, Event Hubs con endpoint Kafka |
| Proyecciones / caché | Redis reactivo (scripts Lua atómicos, Pub/Sub) |
| IA generativa | Spring AI 1.0 (cliente OpenAI-compatible: Groq, OpenAI, Azure OpenAI), `SimpleVectorStore`, embeddings TF-IDF propios |
| Resiliencia | Resilience4j (circuit breaker), timeouts, reintentos con backoff, transactional outbox |
| Seguridad | Spring Security WebFlux (API key `X-API-Key`), validación con Bean Validation |
| Observabilidad | Spring Boot Actuator, Micrometer + Prometheus, logs ECS JSON, OpenTelemetry + Jaeger |
| Pruebas | JUnit 5, Mockito, Reactor `StepVerifier`, Testcontainers (PostgreSQL, Kafka, Redis) |
| Infraestructura | Docker, Docker Compose, Kubernetes (AKS), Azure CLI, GitHub Actions |

## Decisiones clave (ADR)

| ADR | Decisión |
|---|---|
| [0001](docs/adr/0001-descomposicion-de-servicios.md) | 3 microservicios + librería `platform-commons`; hexagonal |
| [0002](docs/adr/0002-outbox-y-formato-de-mensajes.md) | Transactional outbox, at-least-once, JSON versionado ([contrato](docs/eventos.md)) |
| [0003](docs/adr/0003-rag-y-vector-store.md) | Spring AI + `SimpleVectorStore` en memoria + embeddings léxicos TF-IDF |
| [0004](docs/adr/0004-anti-alucinacion-y-modo-degradado.md) | Anti-alucinación en capas *fail-closed*; 503 degradado con circuit breaker |
| [0005](docs/adr/0005-alertas-de-escalamiento-rf06.md) | **RF-06:** servicio de alertas con Teams/Slack, SSE e historial idempotente |
| [0006](docs/adr/0006-autenticacion-por-api-key.md) | API key `X-API-Key` stateless, sin claves por defecto |
| [0007](docs/adr/0007-despliegue-en-azure-aks.md) | AKS + PostgreSQL Flexible + Event Hubs (Kafka) + Redis dentro del clúster |

## Cobertura de requerimientos

| Req. | Implementación |
|---|---|
| RF-01 | `POST /triage/pacientes` · Bean Validation con mensajes por campo (RFC 7807 `errores[]`) · regla cruzada diastólica < sistólica · 201 + `Location` |
| RF-02 | `PATCH /triage/pacientes/{id}/estado` (409 con estado actual y solicitado) · `GET /triage/pacientes/{id}` (flags, tiempo en estado, vencimiento SLA) · `GET …/auditoria` |
| RF-03 | Monitor reactivo configurable (`TRIAGE_ESCALAMIENTO_INTERVALO`, `TRIAGE_SLA_*`) · UPDATE condicional atómico con `FOR UPDATE SKIP LOCKED` |
| RF-04 A | `POST /asistente/consulta` → `{respuesta, fuentes[], tipo, protocolosRelacionados[]}` |
| RF-04 B | `GET /asistente/estado-urgencias` desde Redis, proyectado de `triaje.eventos` |
| RF-05 | `GET /triage/reportes/operacion?desde&hasta` → [SQL](triage-service/src/main/resources/sql/reporte_operacion.sql): `generate_series`, subconsulta correlacionada, `ROW_NUMBER()/COUNT() OVER (PARTITION BY hora)`, `FILTER`, p95 *nearest-rank* |
| RF-06 | alertas-service (ADR-0005) |
| RN-03 | Idempotencia en el `UPDATE … WHERE escalado = false AND estado = 'REGISTRADO'` + índice único parcial en auditoría |
| RN-04 | Auditoría *append-only*: sin endpoint de borrado **y** triggers que rechazan UPDATE/DELETE/TRUNCATE |
| RN-05 | ADR-0004 |

## Observabilidad

- **Probes:** `/actuator/health/liveness` y `/actuator/health/readiness` (readiness incluye R2DBC/Redis; el
  circuit breaker del LLM se expone en health pero no saca al pod).
- **Logs estructurados** ECS JSON (Spring Boot 3.4) con `traceId`, `spanId` y `correlationId`
  (`X-Correlation-Id` se acepta, se genera si falta, se devuelve y viaja en los eventos).
- **Métricas Micrometer** (`/actuator/prometheus`): `triage_clasificaciones_total{nivel}`,
  `triage_escalamientos_total{nivel}`, `triage_transiciones_total`, `triage_outbox_publicados_total`,
  `asistente_llm_latencia_seconds{resultado}` (histograma), `asistente_consultas_total{tipo}`,
  `asistente_eventos_procesados_total{resultado}`, `alertas_generadas_total`, `alertas_webhook_total`,
  métricas de Resilience4j y HTTP.
- **Trazas distribuidas (bonus):** OpenTelemetry → Jaeger en local (`http://localhost:16686`).

## Pruebas

```bash
mvn test      # unitarias (sin Docker)
mvn verify    # + integración con Testcontainers (PostgreSQL, Kafka, Redis); requiere Docker
```

| Prueba | Cubre |
|---|---|
| `ClasificadorTriajeTest` | E1–E6, todos los límites de RN-01, nivel más grave, quejas administrativas |
| `EstadoPacienteTest` | Matriz completa de transiciones |
| `TriageApiIT` | E1–E6 por API, 400 por campo, 401, flujo de estados, 409, auditoría, eventos Kafka ordenados con `version`, **idempotencia del escalamiento** (2 ciclos → 1 evento, paciente en consulta nunca escalado), reporte por hora con promedio y p95, auditoría inmutable por SQL |
| `RecuperadorProtocolosTest` | Recuperación correcta por pregunta y ausencia de coincidencias |
| `ConsultaClinicaServiceTest` | Consultas 1-2 citan PROTO-001/002; consulta 3 "sin protocolo" **sin llamar al LLM**; fuente inventada, fuente no recuperada, contenido no fundamentado y JSON inválido → no verificable; LLM caído → degradado |
| `ClienteLlmResilienteTest` | Apertura del circuito, timeout, métrica de latencia |
| `AsistenteApiIT` | API con LLM mockeado, 503 degradado, vista de urgencias desde Kafka con duplicados, desorden y mensaje envenenado |
| `NotificadorWebhookTest`, `AlertasApiIT` | Reintentos 5xx, no reintento 4xx, una sola alerta ante reentregas |

### Pruebas de humo de las APIs

`scripts/pruebas-api.sh` ejecuta 27 verificaciones contra un entorno levantado (local o Azure): salud y
seguridad, clasificación E1–E6, validaciones, flujo de estados y auditoría, reporte de operación,
asistente RAG (con y sin protocolo), estado de urgencias y alertas. Valida el código HTTP y el contenido
de cada respuesta, y guarda el detalle en `resultados-pruebas-<fecha>.txt` (la API key no se escribe en
el archivo).

```bash
chmod +x scripts/pruebas-api.sh

# Contra Azure (URL por defecto http://20.22.36.27)
API_KEY=<clave> ./scripts/pruebas-api.sh

# Contra el entorno local (docker compose)
API_KEY=$(grep ^API_KEY= .env | cut -d= -f2) LOCAL=1 ./scripts/pruebas-api.sh

# Incluyendo escalamiento por SLA y alerta (espera ~6 minutos)
API_KEY=<clave> ESPERAR_ESCALAMIENTO=1 ./scripts/pruebas-api.sh
```

Al final imprime el resumen (`Resultado: N OK, M FALLAS`) y termina con código distinto de cero si alguna
prueba falla. Si `jq` está instalado, las respuestas se muestran formateadas.

## Despliegue en Azure

**URL desplegada:** **http://20.22.36.27**

| Servicio | Endpoint base |
|---|---|
| Triage | `http://20.22.36.27/triage/...` |
| Asistente | `http://20.22.36.27/asistente/...` |
| Alertas | `http://20.22.36.27/alertas/...` |

Todas las rutas requieren el encabezado `X-API-Key`; la clave no se versiona en el repositorio. Probes
públicas: `/actuator/health/liveness` y `/actuator/health/readiness`.

```bash
IP=20.22.36.27; K=<api-key>
curl -s -X POST http://$IP/triage/pacientes -H "X-API-Key: $K" -H 'Content-Type: application/json' \
  -d '{"nombreCompleto":"Paciente E1","edad":54,"frecuenciaCardiaca":130,"presionSistolica":180,
       "presionDiastolica":110,"spo2":97,"temperatura":36.8,"dolor":8,"gcs":15,"quejaPrincipal":"Dolor toracico"}'
curl -s -X POST http://$IP/asistente/consulta -H "X-API-Key: $K" -H 'Content-Type: application/json' \
  -d '{"pregunta":"¿Cuáles son las medidas iniciales ante una crisis hipertensiva?"}'
curl -s http://$IP/asistente/estado-urgencias -H "X-API-Key: $K"
```

### Infraestructura

| Componente | Servicio Azure | Región |
|---|---|---|
| Cómputo | AKS, 2 nodos `Standard_D2s_v6`, complemento *application routing* (NGINX administrado) | East US 2 |
| Imágenes | Azure Container Registry | East US 2 |
| Base de datos | Azure Database for PostgreSQL – Flexible Server (Burstable B1ms) | Central US |
| Mensajería | Azure Event Hubs Standard (endpoint Kafka, SASL_SSL), event hub `triaje.eventos` | East US 2 |
| Redis | Pod dentro del AKS (`deploy/k8s/redis.yaml`) | — |
| LLM | Groq (OpenAI-compatible) vía `LLM_BASE_URL` / `LLM_MODEL` | — |

Manifests en [`deploy/k8s`](deploy/k8s) (Deployments con probes, Services, HPA, PDB, Ingress,
NetworkPolicy) y aprovisionamiento completo en [`deploy/azure/provision.sh`](deploy/azure/provision.sh).

### Cómo desplegar

Requisitos: Azure CLI con sesión iniciada (`az login`), `kubectl` y Docker.

```bash
# Instalación nueva (crea todo desde cero e imprime la URL y la API key)
PG_LOC=centralus \
LLM_API_KEY=<clave> LLM_BASE_URL=https://api.groq.com/openai LLM_MODEL=openai/gpt-oss-120b \
./deploy/azure/provision.sh

# Re-ejecución / actualización: el script es idempotente si se usa el mismo SUFIJO de la primera corrida
SUFIJO=<sufijo> PG_LOC=centralus ./deploy/azure/provision.sh
```

### Decisiones del despliegue

- **Redis dentro del clúster:** Azure Cache for Redis está en retiro y ya no admite instancias nuevas. La
  vista de urgencias es una proyección reconstruible desde Kafka, así que no necesita persistencia
  administrada. En producción: Azure Managed Redis.
- **PostgreSQL en otra región (`PG_LOC`):** la suscripción restringe PostgreSQL Flexible Server en East US 2.
- **Nodos `Standard_D2s_v6`:** la serie B no está permitida en la suscripción; la cuota regional es de
  4 vCPU, por eso el autoescalado se limita a 2 nodos.
- **Build local + `docker push`:** ACR Tasks (`az acr build`) no está disponible en cuentas de prueba.
- **Productor Kafka sin idempotencia en Event Hubs:** la deduplicación la hacen los consumidores por
  `version`/`eventId`, por lo que la garantía de negocio se mantiene.

### Limpieza

```bash
az group delete -n rg-vidacruz-triaje --yes --no-wait
```

## Supuestos

1. **RN-01:** las quejas administrativas se detectan por inclusión, sin importar mayúsculas, tildes ni
   espacios ("Renovación de recetario mensual" → nivel 5), y solo aplican si los signos ya dan nivel 4.
2. **SpO2** se recibe como entero (así lo reportan los oxímetros); la temperatura admite un decimal.
3. **SLA:** "superó" = estrictamente mayor que `fechaRegistro + slaMinutos`. El SLA se fija al registrar
   (cambios posteriores de configuración no reescriben pacientes ya clasificados).
4. **Escalamiento** es un *flag* (el estado sigue `REGISTRADO`); en auditoría se registra como
   `REGISTRADO → REGISTRADO` con `tipoEvento = paciente_escalado` y el detalle del SLA.
5. **Reporte:** horas en UTC, rango `[desde, hasta)` de máximo 31 días, incluye horas sin pacientes;
   la espera se mide del registro a la primera entrada a consulta según la auditoría, y el p95 usa el
   método *nearest-rank* sobre los pacientes que entraron a consulta.
6. **Pacientes activos** (RF-04 B) = estados `REGISTRADO` y `EN_CONSULTA`.
7. **Eventos** sin datos personales (solo `pacienteId`).
8. Una transición al mismo estado (p. ej. `REGISTRADO → REGISTRADO`) se trata como inválida (409).

## Estructura

```
platform-commons/     seguridad API key, correlación, errores RFC 7807, propiedades Kafka
triage-service/       domain · application (puertos, casos de uso) · infrastructure (web, persistence, messaging)
asistente-service/    rag · llm · application · urgencias · web
alertas-service/      domain · application · infrastructure
deploy/k8s/           manifests AKS        deploy/azure/   aprovisionamiento
scripts/              pruebas de humo de las APIs (pruebas-api.sh)
docs/adr/             decisiones           docs/eventos.md contrato de mensajes
```
