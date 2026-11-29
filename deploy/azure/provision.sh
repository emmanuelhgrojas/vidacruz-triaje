#!/usr/bin/env bash
# Aprovisiona la infraestructura en Azure y despliega en AKS.
# Requisitos: az CLI autenticado (az login), kubectl, Docker.
# Idempotente: se puede relanzar con el mismo SUFIJO y salta lo que ya existe.
# Uso: SUFIJO=abc123 PG_LOC=centralus LLM_API_KEY=... ./deploy/azure/provision.sh
set -euo pipefail

RG=${RG:-rg-vidacruz-triaje}
LOC=${LOC:-eastus2}
# Algunas cuentas gratuitas restringen PostgreSQL en ciertas regiones: se puede mover aparte
PG_LOC=${PG_LOC:-$LOC}
SUFIJO=${SUFIJO:-$(openssl rand -hex 3)}
ACR=${ACR:-acrvidacruz$SUFIJO}
AKS=${AKS:-aks-vidacruz}
PG=${PG:-pg-vidacruz-$SUFIJO}
EH=${EH:-eh-vidacruz-$SUFIJO}
PG_PASSWORD=${PG_PASSWORD:-$(openssl rand -base64 24 | tr -d '/+=')}
API_KEY=${API_KEY:-$(openssl rand -hex 24)}
RAIZ=$(cd "$(dirname "$0")/../.." && pwd)

echo ">> Registrando proveedores de recursos (necesario en suscripciones nuevas)"
for ns in Microsoft.Compute Microsoft.ContainerService Microsoft.ContainerRegistry Microsoft.DBforPostgreSQL Microsoft.Cache Microsoft.EventHub Microsoft.Network; do
  az provider register --namespace "$ns" --wait -o none
done

echo ">> Grupo de recursos y registro de contenedores"
az group create -n "$RG" -l "$LOC" -o none
az acr show -n "$ACR" -o none 2>/dev/null || az acr create -g "$RG" -n "$ACR" --sku Standard -o none

echo ">> AKS (2 nodos, app routing, autoescalado de nodos) con acceso al ACR"
az aks show -g "$RG" -n "$AKS" -o none 2>/dev/null || az aks create -g "$RG" -n "$AKS" --node-count 2 --node-vm-size "${NODE_SIZE:-Standard_D2s_v6}" \
  --enable-app-routing --enable-cluster-autoscaler --min-count 2 --max-count 2 \
  --attach-acr "$ACR" --generate-ssh-keys -o none
az aks get-credentials -g "$RG" -n "$AKS" --overwrite-existing

echo ">> Azure Database for PostgreSQL (Flexible Server) en $PG_LOC"
if az postgres flexible-server show -g "$RG" -n "$PG" -o none 2>/dev/null; then
  echo "   ya existe: se reinicia la contrasena del admin para que coincida con el Secret"
  az postgres flexible-server update -g "$RG" -n "$PG" --admin-password "$PG_PASSWORD" -o none
else
  az postgres flexible-server create -g "$RG" -n "$PG" -l "$PG_LOC" --tier Burstable --sku-name Standard_B1ms \
    --version 16 --admin-user triage --admin-password "$PG_PASSWORD" --public-access 0.0.0.0 -o none
fi
az postgres flexible-server db show -g "$RG" --server-name "$PG" --name triage -o none 2>/dev/null \
  || az postgres flexible-server db create -g "$RG" --server-name "$PG" --name triage -o none

echo ">> Redis: se despliega dentro del AKS (Azure Cache for Redis esta en retiro)"
REDIS_KEY=${REDIS_KEY:-$(openssl rand -hex 24)}

echo ">> Event Hubs (endpoint Kafka) + topic triaje.eventos"
az eventhubs namespace show -g "$RG" -n "$EH" -o none 2>/dev/null \
  || az eventhubs namespace create -g "$RG" -n "$EH" -l "$LOC" --sku Standard -o none
az eventhubs eventhub show -g "$RG" --namespace-name "$EH" -n triaje.eventos -o none 2>/dev/null \
  || az eventhubs eventhub create -g "$RG" --namespace-name "$EH" -n triaje.eventos --partition-count 4 -o none
EH_CONN=$(az eventhubs namespace authorization-rule keys list -g "$RG" --namespace-name "$EH" \
  --authorization-rule-name RootManageSharedAccessKey --query primaryConnectionString -o tsv)

echo ">> Imagenes: build local con Docker y push al ACR"
# (az acr build / ACR Tasks no esta permitido en cuentas de prueba gratuitas)
az acr login -n "$ACR"
for m in triage-service asistente-service alertas-service; do
  docker build --build-arg MODULE="$m" -t "$ACR.azurecr.io/$m:latest" "$RAIZ"
  docker push "$ACR.azurecr.io/$m:latest"
done

echo ">> Secret y manifiestos"
kubectl apply -f "$RAIZ/deploy/k8s/namespace.yaml"
kubectl -n vidacruz create secret generic vidacruz-secrets --dry-run=client -o yaml \
  --from-literal=DB_PASSWORD="$PG_PASSWORD" \
  --from-literal=REDIS_PASSWORD="$REDIS_KEY" \
  --from-literal=KAFKA_SASL_JAAS_CONFIG="org.apache.kafka.common.security.plain.PlainLoginModule required username=\"\$ConnectionString\" password=\"$EH_CONN\";" \
  --from-literal=APP_SECURITY_API_KEYS="medicos:$API_KEY" \
  --from-literal=LLM_API_KEY="${LLM_API_KEY:-sin-configurar}" \
  --from-literal=ALERTAS_WEBHOOK_URL="${ALERTAS_WEBHOOK_URL:-}" | kubectl apply -f -

TMP=$(mktemp -d)
cp "$RAIZ"/deploy/k8s/*.yaml "$TMP"/
sed -i.bak \
  -e "s#REEMPLAZAR_ACR#$ACR#g" \
  -e "s#REEMPLAZAR-eventhubs#$EH#g" \
  -e "s#REEMPLAZAR-pg#$PG#g" \
  -e "s#LLM_BASE_URL: .*#LLM_BASE_URL: ${LLM_BASE_URL:-https://api.openai.com}#" \
  -e "s#LLM_MODEL: .*#LLM_MODEL: ${LLM_MODEL:-gpt-4o-mini}#" "$TMP"/*.yaml
rm -f "$TMP"/*.bak "$TMP"/secret.example.yaml
kubectl apply -k "$TMP"

kubectl -n vidacruz rollout status deploy/redis --timeout=180s
kubectl -n vidacruz rollout status deploy/triage-service --timeout=300s
kubectl -n vidacruz rollout status deploy/asistente-service --timeout=300s
kubectl -n vidacruz rollout status deploy/alertas-service --timeout=300s
echo ">> Esperando la IP publica del ingress"
IP=""
for i in $(seq 1 60); do
  IP=$(kubectl -n vidacruz get ingress vidacruz -o jsonpath='{.status.loadBalancer.ingress[0].ip}' 2>/dev/null || true)
  [[ -n "$IP" ]] && break
  sleep 10
done
kubectl -n vidacruz set env deploy/alertas-service TRIAGE_URL_PUBLICA="http://$IP"

cat <<INFO
Despliegue listo:
  URL base:  http://$IP   (/triage, /asistente, /alertas)
  API key:   $API_KEY
INFO
