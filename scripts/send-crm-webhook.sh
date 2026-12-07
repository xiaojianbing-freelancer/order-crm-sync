#!/usr/bin/env bash
# Simulates the CRM calling us back when a sales rep moves a deal to another stage.
# Usage: scripts/send-crm-webhook.sh <ORDER_EXTERNAL_REF> <closed_won|closed_lost> [event_id]
set -euo pipefail
REF=${1:?order externalRef, e.g. ORD-1A2B3C4D}
STAGE=${2:?closed_won or closed_lost}
EVENT_ID=${3:-crm_evt_$(date +%s%N)}
SECRET=${CRM_WEBHOOK_SECRET:-demo-webhook-secret}
URL=${WEBHOOK_URL:-http://localhost:8080/api/crm/webhook}

BODY="{\"eventId\":\"$EVENT_ID\",\"type\":\"deal.stage_changed\",\"externalId\":\"$REF\",\"stage\":\"$STAGE\"}"
TS=$(date +%s)
SIG=$(printf '%s' "$TS.$BODY" | openssl dgst -sha256 -hmac "$SECRET" -hex | sed 's/^.* //')

curl -sS -X POST "$URL" -H "Content-Type: application/json" \
  -H "X-Timestamp: $TS" -H "X-Signature: sha256=$SIG" --data-raw "$BODY"
echo
