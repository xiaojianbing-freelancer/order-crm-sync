# Order → CRM Sync (Spring Boot)

Reliable two-way sync between an order system and a CRM (HubSpot / Salesforce / Zoho / Pipedrive style):

- **Outbound:** every order change is pushed to the CRM as a deal upsert, using the
  **transactional outbox** pattern, **exponential backoff with jitter**, and a **dead-letter** state you can replay.
- **Inbound:** the CRM calls back when a sales rep moves a deal; the webhook is **HMAC-signed**, **replay-protected**
  and **de-duplicated**, and does not echo the change back (no sync loops).

Runs fully offline: `docker compose` starts PostgreSQL and a WireMock "CRM".

![Java 17+](https://img.shields.io/badge/Java-17%2B-blue) ![Spring Boot 3.5](https://img.shields.io/badge/Spring%20Boot-3.5-green) ![PostgreSQL 16](https://img.shields.io/badge/PostgreSQL-16-336791) ![Testcontainers](https://img.shields.io/badge/tests-Testcontainers%20%2B%20WireMock-orange)

## Why an outbox?

Calling the CRM directly inside `POST /orders` has two classic failures: the CRM is down so checkout fails, or
the DB commit fails after the CRM call so the CRM has a deal for an order that doesn't exist.
Here the order and an `outbox_events` row are written in **one local transaction**; a background relay delivers
the event later. Orders are never lost and checkout never waits for the CRM.

```
                    ┌──────────── one DB transaction ───────────┐
POST /api/orders ──▶│ INSERT orders   +   INSERT outbox_events  │
                    └───────────────────────────────────────────┘
                                          │
          OutboxScheduler (every 1s) ─▶ OutboxRelay
             SELECT ... FOR UPDATE SKIP LOCKED   (safe with N app instances)
             PUT /crm/v1/deals/{externalRef}     (idempotent upsert + Idempotency-Key)
                 ├─ 2xx            → SENT, save CRM deal id on the order
                 ├─ 5xx/429/IO     → retry in 2s, 4s, 8s ... (cap 5m, +20% jitter)
                 └─ other 4xx / max attempts → DEAD  → GET /api/sync/outbox, POST .../retry

CRM ──POST /api/crm/webhook──▶ verify HMAC + timestamp ─▶ de-duplicate eventId ─▶ update order status
       X-Timestamp, X-Signature: sha256=...                  (no outbox event → no echo back to CRM)
```

## Quick start

```bash
docker compose up --build
# app :8080   fake CRM :8089 (see what it received at http://localhost:8089/__admin/requests)
```

### 1. Create an order

```bash
curl -s -X POST localhost:8080/api/orders -H 'Content-Type: application/json' \
  -d '{"customerName":"Jane Doe","customerEmail":"jane@example.com","amountMinor":4990,"currency":"USD"}'
```

```json
{"id":1,"externalRef":"ORD-8EDC7C48","customerName":"Jane Doe","customerEmail":"jane@example.com","amountMinor":4990,
 "currency":"USD","status":"NEW","crmDealId":null,"crmSyncedAt":null,"createdAt":"2026-12-07T19:07:33.761634058Z"}
```

A moment later the relay has pushed it:

```bash
curl -s localhost:8080/api/orders/1
```

```json
{
  "id": 1,
  "externalRef": "ORD-8EDC7C48",
  "status": "NEW",
  "crmDealId": "deal_ORD-8EDC7C48",
  "crmSyncedAt": "2026-12-07T19:07:33.945874Z",
  ...
}
```

What the CRM received:

```
PUT /crm/v1/deals/ORD-8EDC7C48
Authorization: Bearer demo-token
Idempotency-Key: outbox-1

{"externalId":"ORD-8EDC7C48","title":"Order ORD-8EDC7C48","amount":49.90,"currency":"USD","stage":"open",
 "contact":{"name":"Jane Doe","email":"jane@example.com"}}
```

### 2. CRM outage

Stop the CRM, create an order, start it again (`docker compose stop crm` / `start crm`). Log from a real run:

```
Outbox 2 failed (attempt 1), retry in PT2.059S: CRM unreachable: I/O error on PUT request ...
Outbox 2 failed (attempt 2), retry in PT4.506S: CRM unreachable: I/O error on PUT request ...
Outbox 2 failed (attempt 3), retry in PT8.004S: CRM unreachable: I/O error on PUT request ...
Outbox 2 -> CRM deal deal_ORD-D8A93020 (attempt 4)
```

```bash
curl -s localhost:8080/api/sync/stats
# {"PENDING":0,"SENT":2,"DEAD":0}
```

### 3. CRM calls back (deal won)

`scripts/send-crm-webhook.sh` signs the body as `HMAC_SHA256(secret, "<timestamp>.<body>")`:

```bash
scripts/send-crm-webhook.sh ORD-8EDC7C48 closed_won crm_evt_100
# {"result":"applied"}
scripts/send-crm-webhook.sh ORD-8EDC7C48 closed_won crm_evt_100
# {"result":"duplicate"}
curl -s localhost:8080/api/orders/1     # "status": "CONFIRMED"
```

Bad signature or a timestamp older than 5 minutes → `401` (RFC 7807 problem JSON).

## API

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/orders` | Create order (+ outbox event) |
| `GET` | `/api/orders/{id}` | Order incl. `crmDealId`, `crmSyncedAt` |
| `POST` | `/api/orders/{id}/confirm` / `cancel` | Change status (+ outbox event) |
| `POST` | `/api/crm/webhook` | Inbound CRM events (`X-Timestamp`, `X-Signature`) |
| `GET` | `/api/sync/stats` | Outbox counts by status |
| `GET` | `/api/sync/outbox?status=DEAD` | Inspect failed events, with `lastError` |
| `POST` | `/api/sync/outbox/{id}/retry` | Replay a DEAD event after fixing the cause |

## Configuration

| Property / env | Default | |
|---|---|---|
| `CRM_BASE_URL` | `http://localhost:8089` | CRM API root |
| `CRM_API_TOKEN` | `demo-token` | Sent as `Authorization: Bearer` |
| `CRM_WEBHOOK_SECRET` | `demo-webhook-secret` | Shared secret for inbound signatures |
| `sync.outbox.max-attempts` | `6` | Then `DEAD` |
| `sync.outbox.initial-backoff` / `max-backoff` | `2s` / `5m` | Exponential, with jitter |
| `sync.crm.connect-timeout` / `read-timeout` | `2s` / `5s` | A slow CRM can't stall the relay |

Adapting to a real CRM means changing `CrmDealPayload` (field mapping) and `CrmClient` (endpoint/auth); the
outbox, retries and webhook handling stay the same.

## Tests

```bash
./mvnw test      # needs Docker (Testcontainers starts PostgreSQL 16; WireMock runs in-process)
```

9 tests against a real PostgreSQL:

- order is pushed as an upsert with auth + idempotency headers and the correct payload; checkout makes no remote call
- 503 → retried → succeeds after recovery
- 422 → straight to `DEAD`; replay endpoint re-queues it and it is delivered
- persistent 500 → `DEAD` after `max-attempts`
- **4 relays in parallel over 40 events → exactly 40 CRM calls** (`FOR UPDATE SKIP LOCKED`)
- scheduler end-to-end: every order synced exactly once
- signed webhook applies the stage, duplicate is ignored, no outbox event created (no loop)
- bad signature / old timestamp → 401
- backoff doubles, is capped and jittered

## Project layout

```
src/main/java/com/example/crmsync
├── order/     Order entity, service (writes order + outbox in one tx), REST API
├── outbox/    OutboxEvent, relay (claim → send → mark), scheduler, ops endpoints
├── crm/       CrmClient (RestClient + timeouts + error classification), payload mapping
├── webhook/   HMAC verifier (constant-time compare), inbound de-duplication, controller
└── config/    Typed properties, HTTP client, error handler
wiremock/      Fake CRM stubs used by docker compose
```
