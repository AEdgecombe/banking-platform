# Service boundaries

Four Spring Boot services sit behind one gateway. Each owns one PostgreSQL schema and never reads another service's tables. They share code only through `platform-common` (errors, token checking, request IDs, event shapes).

| Service | Owns | Public API | Talks to |
|---|---|---|---|
| user-service | `users`, the token signing key | `POST /api/auth/register`, `POST /api/auth/login` | nobody |
| account-service | `accounts`, balances, the outbox | `/api/accounts`, `/api/transfers` | user-service (public key), the other two (events) |
| transaction-service | `transactions` | `GET /api/accounts/{id}/transactions` | user-service (public key) |
| notification-service | `notifications` | `GET /api/notifications` | user-service (public key) |

## Routing

The CLI only knows one address. The gateway ([gateway/nginx.conf](../gateway/nginx.conf)) picks the service by path, and the AWS load balancer will use the same rules. `/internal/*` and `/.well-known/*` are never routed from outside.

## Tokens

user-service signs JWTs with an RSA private key that only it holds. The others fetch the public key from its `/.well-known/jwks.json`, cache it, and check tokens locally. A leak from any other service can't be used to forge a login. The cost is one more secret to manage (the private key) and a startup dependency: a service can't check its first token until user-service answers.

## Transfers across services

A transfer only touches balances, and balances all live in account-service, so it stays one database transaction: both rows locked lowest ID first, both updated, or neither. No distributed transaction and no saga.

What spans services is the history. account-service writes each change and an event describing it in the same transaction (the outbox). A relay then delivers the events to transaction-service and notification-service:

- **An event exists if and only if the change committed.** No lost history, no history for a transfer that rolled back.
- **Delivery is at least once.** A failed send is retried with backoff (1 s up to 1 min). Receivers record each event ID and skip repeats.
- **History lags by up to about a second.** A transfer is final the moment account-service answers; it shows up in history shortly after.
- **A slow receiver can't hold up the other.** Each destination has its own outbox row.
- **Ownership is copied, not looked up.** transaction-service learns who owns an account from the "account opened" event, so a history request never calls account-service.

`outbox_pending` in Prometheus shows how far behind delivery is. If it keeps growing, a receiver is down.

## Service-to-service calls

`/internal/events` needs the shared `BANKING_INTERNAL_TOKEN` in `X-Internal-Token`. A service with no token configured refuses every internal call. On AWS, security groups add a second layer: only the app tier can reach the services at all.

## Following one request

The gateway gives each request an `X-Request-Id` (or keeps the caller's). Every service puts it in its log lines as `[service,requestId]`, and the outbox carries it with each event, so a transfer can be followed from the gateway through account-service to the history and notification it produced.

## What I'd change at real scale

- Separate database users per schema, so the boundary is enforced by PostgreSQL rather than by convention.
- Short-lived service credentials (mTLS or signed service tokens) instead of one shared internal token.
- A message broker (SQS or Kafka) instead of HTTP from the outbox, once there are more than a couple of receivers.
