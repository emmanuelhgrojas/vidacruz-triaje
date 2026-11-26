# ADR-0007 — Despliegue en Azure: AKS + servicios administrados

- **Estado:** aceptada

## Decisión
| Componente | Servicio Azure |
|---|---|
| Orquestación | **AKS** (complemento *application routing* = NGINX administrado, autoescalado de nodos) |
| Imágenes | **Azure Container Registry** (`az acr build`, AKS con `--attach-acr`) |
| PostgreSQL | **Azure Database for PostgreSQL – Flexible Server** (`sslMode=require`) |
| Redis | **Azure Cache for Redis** (TLS 6380; soporta Lua y Pub/Sub) |
| Kafka | **Azure Event Hubs, endpoint Kafka** (SASL_SSL/PLAIN). Sin cambios de código: solo configuración |
| LLM | OpenAI o **Azure OpenAI** vía `LLM_BASE_URL` |

Se eligió **AKS** sobre Azure Container Apps porque el enunciado pide manifests Kubernetes (Deployment,
Service, probes) y porque da control explícito de probes, HPA, PDB, NetworkPolicy y `securityContext`.

## Manifests (deploy/k8s)
- `Deployment` por servicio: 2 réplicas, *rolling update* sin indisponibilidad, `startupProbe` +
  `livenessProbe` (`/actuator/health/liveness`) + `readinessProbe` (`/actuator/health/readiness`),
  `preStop` + *graceful shutdown*, usuario no root, FS de solo lectura, *spread* por zona.
- `HorizontalPodAutoscaler` (CPU 70 %), `PodDisruptionBudget`, `Ingress` (timeout largo para SSE),
  `NetworkPolicy`, `ConfigMap` y `Secret` (plantilla).
- `deploy/azure/provision.sh` aprovisiona todo con `az` CLI y despliega con kustomize.

## Consecuencias / evolución
- Productor Kafka con `enable.idempotence=false` en Event Hubs (configurable); la deduplicación la hacen
  los consumidores por `version`/`eventId`, así que la garantía de negocio no cambia.
- Producción: secretos en **Key Vault + Secrets Store CSI** con *Workload Identity*, TLS con cert-manager,
  red privada (Private Endpoints) para PostgreSQL/Redis/Event Hubs, y Azure Monitor/Managed Prometheus.
