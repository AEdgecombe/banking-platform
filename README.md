# Banking Platform

A small banking backend in three tiers: a Java CLI, a Spring Boot API, and PostgreSQL with Redis. Over ten weeks it turns into microservices on AWS, built by TeamCity, deployed with Terraform and watched in Grafana. The plan is in [docs/roadmap.md](docs/roadmap.md).

Weeks 1 to 6 are done. From the CLI or the REST API you can open accounts, deposit, withdraw, transfer and see transaction history. Every API call except register and login needs a token from `POST /api/auth/login`. The app is split into four services behind one gateway; see [docs/services.md](docs/services.md). The money rules live in `AccountService`, and the `MoneyMovement` tests in [`AccountServiceTest`](account-service/src/test/java/com/example/service/AccountServiceTest.java) spell them out.

## Run it

You need JDK 21, Maven and Docker.

```bash
cp .env.example .env    # then set BANKING_JWT_PRIVATE_KEY, using the openssl line in the file
docker compose up -d    # PostgreSQL, Redis and the gateway on :8080
mvn clean verify        # all tests; integration tests start their own containers
set -a; . ./.env; set +a

java -jar user-service/target/user-service.jar &                # :8081 register, login
java -jar account-service/target/account-service.jar &          # :8082 accounts, transfers
java -jar transaction-service/target/transaction-service.jar &  # :8083 history
java -jar notification-service/target/notification-service.jar &  # :8084 notifications
java -jar cli/target/banking-cli.jar                            # talks to the gateway on :8080
```

Each service keeps its own schema and migration history. If you ran an older version, reset the local database once with `docker compose down -v`.

## Services

| Service | Port | Owns | Paths |
|---|---|---|---|
| user-service | 8081 | `users` schema, signing key | `/api/auth/*` |
| account-service | 8082 | `accounts` schema, balances, transfers | `/api/accounts`, `/api/transfers` |
| transaction-service | 8083 | `transactions` schema, history | `/api/accounts/{id}/transactions` |
| notification-service | 8084 | `notifications` schema | `/api/notifications` |

The gateway ([gateway/nginx.conf](gateway/nginx.conf)) routes by path, the same way the AWS load balancer will. user-service signs tokens with an RSA private key; the other services only fetch the public key from its `/.well-known/jwks.json`, so they can check tokens but never create them. Every request carries an `X-Request-Id` that shows up in each service's log lines.

account-service writes each change and an event describing it in one database transaction (an outbox). A background relay delivers the events to transaction-service and notification-service, retrying until it gets through, so history shows up within about a second and is never lost.

## CI

TeamCity builds and tests each module on every push that touches it, and the whole repo nightly. A nightly "Security scan" build runs gitleaks over the git history and OWASP Dependency-Check over the dependencies (`mvn -Psecurity-scan -DskipTests verify`, needs `NVD_API_KEY`). The pipeline is defined in [.teamcity/settings.kts](.teamcity/settings.kts). To run the server and agent locally:

```bash
docker compose -f ci/teamcity/docker-compose.yml up -d   # then open http://localhost:8111
```

## Architecture

Each tier only talks to the one next to it, so the CLI never touches the database.

![Current architecture: the Java CLI calls an nginx gateway, which routes by path to user-service, account-service, transaction-service and notification-service; account-service sends events to the transaction and notification services through an outbox and fetches user-service's public key; each service uses its own PostgreSQL schema and account-service caches accounts in Redis](docs/images/architecture-now.png)

Where it's heading in weeks 7 to 9:

![Target AWS architecture: the CLI reaches an Application Load Balancer in public subnets over HTTPS; four Spring Boot services on ECS and Prometheus with Grafana run in private app subnets; RDS PostgreSQL and ElastiCache Redis sit in private data subnets; Grafana reads RDS, Redis and ALB metrics from CloudWatch](docs/images/architecture-aws.png)

Grafana never connects to RDS or Redis. It reads their metrics from CloudWatch, so the data tier only accepts traffic from the services. The Mermaid sources for both diagrams are in [docs/diagrams](docs/diagrams).
