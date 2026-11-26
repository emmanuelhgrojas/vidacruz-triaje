#!/usr/bin/env bash
# Levanta todo el sistema con un solo comando. Genera .env con secretos aleatorios la primera vez.
set -euo pipefail
cd "$(dirname "$0")"

aleatorio() { openssl rand -hex 24 2>/dev/null || LC_ALL=C tr -dc 'a-f0-9' </dev/urandom | head -c 48; }

if [[ ! -f .env ]]; then
  cat > .env <<ENV
# Generado por run.sh - NO commitear (esta en .gitignore)
DB_PASSWORD=$(aleatorio)
REDIS_PASSWORD=$(aleatorio)
API_KEY=$(aleatorio)
# Opcional: clave del proveedor LLM (OpenAI o compatible). Sin ella el asistente opera en modo degradado.
LLM_API_KEY=${LLM_API_KEY:-}
LLM_MODEL=gpt-4o-mini
# Opcional: webhook de Microsoft Teams (Workflows) o Slack para RF-06
ALERTAS_WEBHOOK_URL=
ALERTAS_WEBHOOK_FORMATO=teams
ENV
  echo ">> .env generado con secretos aleatorios"
fi

docker compose up --build -d --wait

API_KEY=$(grep '^API_KEY=' .env | cut -d= -f2)
cat <<INFO

VidaCruz levantado:
  Triage     http://localhost:8081   (POST /triage/pacientes, ...)
  Asistente  http://localhost:8082   (POST /asistente/consulta, GET /asistente/estado-urgencias)
  Alertas    http://localhost:8083   (GET /alertas, GET /alertas/stream)
  Jaeger     http://localhost:16686
  API key    X-API-Key: ${API_KEY}

Prueba rapida:
  curl -s -X POST localhost:8081/triage/pacientes -H "X-API-Key: ${API_KEY}" -H 'Content-Type: application/json' \\
    -d '{"nombreCompleto":"Paciente E1","edad":54,"frecuenciaCardiaca":130,"presionSistolica":180,"presionDiastolica":110,"spo2":97,"temperatura":36.8,"dolor":8,"gcs":15,"quejaPrincipal":"Dolor toracico"}'
INFO
