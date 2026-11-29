#!/usr/bin/env bash
# Pruebas de humo de las APIs de VidaCruz. Ejecuta los flujos principales y guarda el resultado en un .txt
# En Azure la salud de los pods se verifica con kubectl (las probes no se exponen por el ingress).
#
# Uso:
#   API_KEY=<clave> ./scripts/pruebas-api.sh                      # Azure (URL por defecto)
#   API_KEY=<clave> BASE=http://20.22.36.27 ./scripts/pruebas-api.sh
#   API_KEY=<clave> LOCAL=1 ./scripts/pruebas-api.sh              # docker compose local (8081/8082/8083)
#   ESPERAR_ESCALAMIENTO=1 ...                                    # ademas espera ~6 min y verifica RF-03/RF-06
set -uo pipefail

: "${API_KEY:?Defina API_KEY con la clave X-API-Key}"
BASE=${BASE:-http://20.22.36.27}
if [[ "${LOCAL:-0}" == "1" ]]; then
  T=http://localhost:8081; A=http://localhost:8082; L=http://localhost:8083
else
  T=$BASE; A=$BASE; L=$BASE
fi
SALIDA=${SALIDA:-resultados-pruebas-$(date +%Y%m%d-%H%M%S).txt}
TMP=$(mktemp)
OK=0; FALLAS=0

log() { echo -e "$*" | tee -a "$SALIDA"; }
bonito() { if command -v jq >/dev/null 2>&1; then jq . 2>/dev/null || cat; else cat; fi; }

# prueba "<nombre>" <codigo_esperado> "<texto_esperado_en_respuesta|->" <metodo> <url> [json]
prueba() {
  local nombre=$1 esperado=$2 contiene=$3 metodo=$4 url=$5 cuerpo=${6:-}
  local args=(-s -o "$TMP" -w "%{http_code}" -X "$metodo" "$url" -H "X-API-Key: $API_KEY")
  [[ -n "$cuerpo" ]] && args+=(-H 'Content-Type: application/json' -d "$cuerpo")
  local codigo
  codigo=$(curl "${args[@]}" 2>/dev/null || echo "000")
  local estado="OK"
  [[ "$codigo" != "$esperado" ]] && estado="FALLA"
  if [[ "$contiene" != "-" ]] && ! grep -q -- "$contiene" "$TMP"; then estado="FALLA"; fi
  [[ "$estado" == "OK" ]] && OK=$((OK + 1)) || FALLAS=$((FALLAS + 1))
  log "\n[$estado] $nombre"
  log "  $metodo $url"
  [[ -n "$cuerpo" ]] && log "  Body: $cuerpo"
  log "  HTTP $codigo (esperado $esperado)$([[ "$contiene" != "-" ]] && echo ", debe contener: $contiene")"
  bonito < "$TMP" | sed 's/^/    /' | tee -a "$SALIDA"
}

paciente() {
  printf '{"nombreCompleto":"%s","edad":%s,"frecuenciaCardiaca":%s,"presionSistolica":%s,"presionDiastolica":%s,"spo2":%s,"temperatura":%s,"dolor":%s,"gcs":%s,"quejaPrincipal":"%s"}' "$@"
}
id_de() { grep -o '"id":"[^"]*' "$TMP" | head -1 | cut -d'"' -f4; }

: > "$SALIDA"
log "=================================================================="
log " Pruebas de APIs VidaCruz - $(date '+%Y-%m-%d %H:%M:%S %Z')"
log " Triage: $T | Asistente: $A | Alertas: $L"
log "=================================================================="

log "\n---------------- Salud y seguridad ----------------"
if [[ "${LOCAL:-0}" == "1" ]]; then
  prueba "Readiness triage (publico)" 200 "UP" GET "$T/actuator/health/readiness"
elif command -v kubectl >/dev/null 2>&1; then
  # En Azure el ingress solo expone /triage, /asistente y /alertas; las probes se verifican en el cluster
  listos=$(kubectl -n vidacruz get deploy triage-service asistente-service alertas-service redis \
    -o jsonpath='{range .items[*]}{.metadata.name}={.status.readyReplicas}/{.spec.replicas} {end}' 2>/dev/null)
  if [[ -n "$listos" ]] && ! echo "$listos" | grep -Eq '=/|=0/'; then r="OK"; OK=$((OK + 1)); else r="FALLA"; FALLAS=$((FALLAS + 1)); fi
  log "\n[$r] Pods listos en AKS (readiness)\n  $listos"
else
  log "\n[OMITIDA] Readiness: en Azure las probes no se exponen por el ingress (instale kubectl para verificarlas)"
fi
codigo=$(curl -s -o /dev/null -w "%{http_code}" "$T/triage/pacientes/00000000-0000-0000-0000-000000000000")
if [[ "$codigo" == "401" ]]; then OK=$((OK + 1)); r="OK"; else FALLAS=$((FALLAS + 1)); r="FALLA"; fi
log "\n[$r] Sin API key -> 401\n  HTTP $codigo (esperado 401)"

log "\n---------------- RF-01 Registro y clasificacion (E1-E6) ----------------"
prueba "E1 -> CRITICO"      201 '"nivel":"CRITICO"'      POST "$T/triage/pacientes" "$(paciente 'Paciente E1' 54 130 180 110 97 36.8 8 15 'Dolor toracico')"
ID_CRITICO=$(id_de)
prueba "E2 -> URGENTE"      201 '"nivel":"URGENTE"'      POST "$T/triage/pacientes" "$(paciente 'Paciente E2' 40 95 150 95 91 37.0 4 15 'Dificultad para respirar')"
prueba "E3 -> URGENTE_2"    201 '"nivel":"URGENTE_2"'    POST "$T/triage/pacientes" "$(paciente 'Paciente E3' 30 88 130 85 98 38.2 6 15 'Fiebre')"
prueba "E4 -> NO_URGENTE"   201 '"nivel":"NO_URGENTE"'   POST "$T/triage/pacientes" "$(paciente 'Paciente E4' 25 72 120 80 99 36.5 2 15 'Herida por cortar')"
prueba "E5 -> NO_URGENTE_2" 201 '"nivel":"NO_URGENTE_2"' POST "$T/triage/pacientes" "$(paciente 'Paciente E5' 60 70 115 75 99 36.4 0 15 'Renovacion de recetario')"
prueba "E6 -> CRITICO"      201 '"nivel":"CRITICO"'      POST "$T/triage/pacientes" "$(paciente 'Paciente E6' 70 35 80 50 85 35.9 0 6 'Inconsciente')"

log "\n---------------- RF-01 Validaciones ----------------"
prueba "FC fuera de rango -> 400" 400 "frecuenciaCardiaca" POST "$T/triage/pacientes" "$(paciente 'Paciente X' 40 300 120 80 98 36.5 0 15 'Mareo')"
prueba "Diastolica >= sistolica -> 400" 400 "presionDiastolica" POST "$T/triage/pacientes" "$(paciente 'Paciente Y' 40 80 120 130 98 36.5 0 15 'Mareo')"

log "\n---------------- RF-02 Flujo de estados y auditoria ----------------"
prueba "Registrar paciente para flujo" 201 '"estado":"REGISTRADO"' POST "$T/triage/pacientes" "$(paciente 'Flujo Estados' 45 88 130 85 98 38.2 6 15 'Fiebre')"
ID=$(id_de)
prueba "REGISTRADO -> EN_CONSULTA" 200 '"estado":"EN_CONSULTA"' PATCH "$T/triage/pacientes/$ID/estado" '{"estado":"EN_CONSULTA"}'
prueba "EN_CONSULTA -> ALTA" 200 '"estado":"ALTA"' PATCH "$T/triage/pacientes/$ID/estado" '{"estado":"ALTA"}'
prueba "ALTA -> EN_CONSULTA (invalida) -> 409" 409 "ALTA -> EN_CONSULTA" PATCH "$T/triage/pacientes/$ID/estado" '{"estado":"EN_CONSULTA"}'
prueba "Detalle del paciente" 200 '"flags"' GET "$T/triage/pacientes/$ID"
prueba "Auditoria (3 entradas)" 200 "paciente_alta" GET "$T/triage/pacientes/$ID/auditoria"
prueba "Paciente inexistente -> 404" 404 - GET "$T/triage/pacientes/00000000-0000-0000-0000-000000000000"
prueba "Alta directa REGISTRADO -> ALTA" 201 - POST "$T/triage/pacientes" "$(paciente 'Alta Directa' 33 70 115 75 99 36.4 0 15 'Documentos')"
ID2=$(id_de)
prueba "REGISTRADO -> ALTA" 200 '"estado":"ALTA"' PATCH "$T/triage/pacientes/$ID2/estado" '{"estado":"ALTA"}'

log "\n---------------- RF-05 Reporte de operacion ----------------"
DESDE=$(date -u +%Y-%m-%dT00:00:00Z)
HASTA=$(date -u -d tomorrow +%Y-%m-%dT00:00:00Z 2>/dev/null || date -u -v+1d +%Y-%m-%dT00:00:00Z)
prueba "Reporte del dia (UTC)" 200 '"horas"' GET "$T/triage/reportes/operacion?desde=$DESDE&hasta=$HASTA"
prueba "Rango invalido -> 400" 400 - GET "$T/triage/reportes/operacion?desde=$HASTA&hasta=$DESDE"

log "\n---------------- RF-04 A Asistente clinico (RAG) ----------------"
prueba "Crisis hipertensiva -> PROTO-001" 200 "PROTO-001" POST "$A/asistente/consulta" '{"pregunta":"¿Cuáles son las medidas iniciales ante una crisis hipertensiva?"}'
prueba "Antibiotico en sepsis -> PROTO-002" 200 "PROTO-002" POST "$A/asistente/consulta" '{"pregunta":"¿Cuándo se administra el primer antibiótico en sepsis?"}'
prueba "Diabetes tipo 2 -> SIN_PROTOCOLO" 200 "SIN_PROTOCOLO" POST "$A/asistente/consulta" '{"pregunta":"¿Cuál es el tratamiento de primera línea para la diabetes tipo 2?"}'
prueba "Pregunta vacia -> 400" 400 "pregunta" POST "$A/asistente/consulta" '{"pregunta":""}'

log "\n---------------- RF-04 B Estado de urgencias (desde Kafka) ----------------"
sleep 5
prueba "Estado de urgencias" 200 '"totalActivos"' GET "$A/asistente/estado-urgencias"

log "\n---------------- RF-06 Alertas ----------------"
prueba "Historial de alertas" 200 - GET "$L/alertas"

if [[ "${ESPERAR_ESCALAMIENTO:-0}" == "1" && -n "${ID_CRITICO:-}" ]]; then
  log "\n---------------- RF-03 Escalamiento (esperando ~6 min) ----------------"
  sleep 390
  prueba "Paciente CRITICO escalado" 200 '"escalado":true' GET "$T/triage/pacientes/$ID_CRITICO"
  prueba "Alerta generada para el paciente" 200 "$ID_CRITICO" GET "$L/alertas"
fi

log "\n=================================================================="
log " Resultado: $OK OK, $FALLAS FALLAS"
log " Archivo: $SALIDA"
log "=================================================================="
rm -f "$TMP"
[[ $FALLAS -eq 0 ]]
