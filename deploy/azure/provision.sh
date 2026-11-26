#!/usr/bin/env bash
# Aprovisiona la infraestructura en Azure y despliega en AKS.
# Requisitos: az CLI autenticado (az login), kubectl. Uso:
#   LLM_API_KEY=sk-... ./deploy/azure/provision.sh
set -euo pipefail

RG=${RG:-rg-vidacruz-triaje}
LOC=${LOC:-eastus2}
SUFIJO=${SUFIJO:-$(openssl rand -hex 3)}
ACR=${ACR:-acrvidacruz$SUFIJO}
AKS=${AKS:-aks-vidacruz}
PG=${PG:-pg-vidacruz-$SUFIJO}
REDIS=${REDIS:-redis-vidacruz-$SUFIJO}
EH=${EH:-eh-vidacruz-$SUFIJO}
PG_PASSWORD=${PG_PASSWORD:-$(openssl rand -base64 24 | tr -d '/+=')}
API_KEY=${API_KEY:-$(openssl rand -hex 24)}
RAIZ=$(cd "$(dirname "$0")/../.." && pwd)

echo ">> Grupo de recursos y registro de contenedores"
az group create -n "$RG" -l "$LOC" -o none
az acr create -g "$RG" -n "$ACR" --sku Basic -o none

echo ">> AKS (2 nodos, app routing, autoescalado de nodos) con acceso al ACR"
az aks create -g "$RG" -n "$AKS" --node-count 2 --node-vm-size Standard_B2ms \
  --enable-app-routing --enable-cluster-autoscaler --min-count 2 --max-count 4 \
  --attach-acr "$ACR" --generate-ssh-keys -o none
az aks get-credentials -g "$RG" -n "$AKS" --overwrite-existing

echo ">> Azure Database for PostgreSQL (Flexible Server)"
az postgres flexible-server create -g "$RG" -n "$PG" -l "$LOC" --tier Burstable --sku-name Standard_B1ms \
  --version 16 --admin-user triage --admin-password "$PG_PASSWORD" --public-access 0.0.0.0 -o none
az postgres flexible-server db create -g "$RG" -s "$PG" -d triage -o none

echo ">> Azure Cache for Redis"
az redis create -g "$RG" -n "$REDIS" -l "$LOC" --sku Basic --vm-size c0 -o none
REDIS_KEY=$(az redis list-keys -g "$RG" -n "$REDIS" --query primaryKey -o tsv)

echo ">> Event Hubs (endpoint Kafka) + topic triaje.eventos"
az eventhubs namespace create -g "$RG" -n "$EH" -l "$LOC" --sku Standard -o none
az eventhubs eventhub create -g "$RG" --namespace-name "$EH" -n triaje.eventos --partition-count 4 -o none
EH_CONN=$(az eventhubs namespace authorization-rule keys list -g "$RG" --namespace-name "$EH" \
  -n RootManageSharedAccessKey --query primaryConnectionString -o tsv)

echo ">> Imagenes (build remoto en ACR)"
for m in triage-service asistente-service alertas-service; do
  az acr build -r "$ACR" -t "$m:latest" --build-arg MODULE="$m" "$RAIZ" -o none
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
  -e "s#REEMPLAZAR-redis#$REDIS#g" \
  -e "s#REEMPLAZAR-pg#$PG#g" "$TMP"/*.yaml
kubectl apply -k "$TMP"

kubectl -n vidacruz rollout status deploy/triage-service --timeout=300s
kubectl -n vidacruz rollout status deploy/asistente-service --timeout=300s
kubectl -n vidacruz rollout status deploy/alertas-service --timeout=300s
IP=$(kubectl -n vidacruz get ingress vidacruz -o jsonpath='{.status.loadBalancer.ingress[0].ip}')
kubectl -n vidacruz set env deploy/alertas-service TRIAGE_URL_PUBLICA="http://$IP"

cat <<INFO
Despliegue listo:
  URL base:  http://$IP   (/triage, /asistente, /alertas)
  API key:   $API_KEY
INFO
