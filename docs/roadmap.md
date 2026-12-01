# Roadmap

| Tracker | Progress | Completion |
|---|---:|---:|
| Roadmap weeks | 6 / 10 | 60% |
| LeetCode problems | 95 / 50 | 190% |

## The three tiers

| Tier | Job | Tech | On AWS |
|---|---|---|---|
| Presentation | Takes input, shows output. No business rules. | Java CLI calling the API over HTTPS. Maybe a React app later. | CLI on my laptop and React from S3, both through one CloudFront address with WAF in front. |
| Application | Every banking rule: accounts, transfers, auth. | Spring Boot services (User, Account, Transaction, Notification) with JWT | Containers on ECS behind an internal load balancer, all in private app subnets |
| Data | Stores things. Nothing else. | PostgreSQL, Redis | RDS and ElastiCache (Valkey) in private data subnets |

A tier only talks to the tier next to it. The CLI never touches the database, and the database never takes a connection from the internet.

Terraform, TeamCity and Grafana support the tiers but aren't tiers themselves, and they don't get to break that rule. In particular, Grafana never connects to RDS or Redis. It reads their health from CloudWatch.

![Target AWS architecture](images/architecture-aws.png)

## Code layout

```
banking-platform/
  platform-common/       shared: JSON errors, token checking, request IDs, event shapes
  user-service/          login and tokens (schema users)
  account-service/       balances, transfers, outbox (schema accounts)
  transaction-service/   history (schema transactions)
  notification-service/  messages (schema notifications)
  cli/                   thin CLI client, talks to the gateway only
  gateway/               nginx path routing, the local stand-in for the load balancer
  .teamcity/             pipeline as Kotlin DSL
  ci/                    local TeamCity, security scan config
  monitoring/            prometheus.yml, later Grafana dashboards as JSON
  infra/                 Terraform (week 7)
  frontend/              React (stretch)
```

Service boundaries and trade-offs are in [services.md](services.md).

## Weeks

### Week 1: Setup (done)

JDK 21, Maven, Git, an AWS account with a billing alert, Terraform and the AWS CLI installed. Tiers sketched on paper.

### Week 2: Banking rules (done)

- Accounts, deposits, withdrawals, transfers and transaction history.
- `BigDecimal` for money. No negative or zero amounts, no overdrafts, and a transfer either fully happens or not at all.
- Transfers lock both accounts in a fixed order so two opposite transfers can't deadlock.
- JUnit tests on the service layer, all run with `mvn test`.

### Week 3: PostgreSQL, Redis and the first CI build (done)

- PostgreSQL repositories behind the same interfaces, with Flyway migrations. Tables are grouped into schemas by future service.
- Redis caches account lookups.
- Integration tests use Testcontainers, so nothing has to be installed by hand.
- TeamCity server and agent in Docker, pipeline in `.teamcity/` as Kotlin, running `mvn clean verify` on every push.

### Week 4: REST API (done)

- Spring Boot API with controller, service and repository layers. The CLI is now a thin HTTP client.
- `/actuator/prometheus` exposes metrics, including `transfers_completed_total`, `transfers_failed_total` and `overdraft_rejections_total`.
- OpenAPI spec through springdoc, CORS origins as config (empty by default), and every error returned as JSON with a code, message and field.

### Week 5: Auth (done)

- Register and log in; JWTs with CUSTOMER and ADMIN roles. The first admin comes from environment variables.
- Customers only reach their own accounts. Someone else's account looks like it doesn't exist.
- The CLI logs in, keeps the token in memory and sends it with every request.
- No signing key in the repo.
- A nightly security scan: gitleaks over the git history and OWASP Dependency-Check over the dependencies.

### Week 6: Split into services (done)

- user-service, account-service, transaction-service and notification-service, each with its own schema.
- An nginx gateway routes by path, so the CLI keeps one entry point.
- Transfers stay one transaction in account-service. History and notifications follow through an outbox and are delivered at least once.
- RS256 tokens: only user-service can sign, everyone else checks with its public key.
- One TeamCity build per module from a shared template, plus a nightly full build.
- Request IDs in every log line and a `service` label on every metric.
- Write-up in [services.md](services.md).

### Week 7: Docker, Terraform, AWS

**Docker first.** Containerise every service and run the whole stack in Compose, including Prometheus and Grafana. Get a dashboard working locally before touching AWS.

**Terraform.**

- Remote state in a private, versioned, encrypted S3 bucket with locking.
- Four modules built in order: `network`, `data`, `app`, `edge`. Read every plan before applying.
- One ECR repository per service. Push images by hand this week.
- RDS manages its own master password in Secrets Manager. No secrets in `.tfvars`.
- `terraform destroy` at the end of every session.

**Network.**

| Layer | Subnets (2 AZs) | Resources | Accepts traffic from |
|---|---|---|---|
| Presentation | none (CloudFront is outside the VPC) | CloudFront + WAF | Internet, HTTPS |
| Application | 2 private | Internal load balancer, ECS services | CloudFront (VPC origin), then load balancer only |
| Data | 2 private, no internet route | RDS (5432), ElastiCache (6379) | App tier only |
| (egress) | 2 public | NAT gateway | Nothing inbound |

Built differently from the first plan, which had a public load balancer on 443: the load
balancer is internal and CloudFront reaches it as a VPC origin. That gives one public entry
point for the API and the frontend, HTTPS on the `*.cloudfront.net` name without buying a
domain or certificate, and WAF in front of both. Details in [infra/README.md](../infra/README.md).

- One VPC across two AZs, six subnets.
- The app subnets need a way out to pull images and ship logs. One NAT gateway (about $32 a month) with its single point of failure accepted; VPC endpoints would cost more at about $7 a month each.
- Everything goes in my project's Region.
- Check from my laptop that the database really is unreachable.
- Document how to run it locally and how it's deployed.

### Week 8: Deploy pipeline

The TeamCity chain:

1. Build and test (exists)
2. Build the Docker images and push them to ECR, tagged with the commit SHA, never `latest`
3. `terraform plan`, published as an artifact
4. Manual approval
5. `terraform apply` and roll ECS onto the new tags

The pipeline gets its own narrowly scoped AWS credentials as TeamCity password parameters. I'll break a test on purpose to prove nothing reaches AWS, time a rollback to the previous tag (target: under 10 minutes), and add a post-deploy smoke test that logs in and checks a balance.

### Week 9: Grafana

- Prometheus and Grafana as containers in the app subnets. I'll reach Grafana through SSM port forwarding or a load balancer rule locked to my IP.
- Self-hosted, because the managed versions bill per user and by volume.
- Data sources: Prometheus for services, CloudWatch for RDS, Redis and the load balancer.
- Four dashboards, saved as JSON in `monitoring/`: service health (rate, errors, p95), business (transfers, failures, overdraft rejections), data tier, and load balancer.
- Three alerts to an inbox I actually read:
  - 5xx above 2% for 5 minutes
  - healthy targets below 1
  - RDS CPU above 80% for 10 minutes

### Week 10: Break it and rebuild it

- Stop a container, then an AZ's worth of resources, and watch what the CLI does and whether the right alert fires within 5 minutes.
- `terraform destroy`, then rebuild everything through Terraform and TeamCity in under 30 minutes. Anything I fix by hand is a gap to automate.
- Tidy the docs, tear down what I don't need, and check the bill a few days later to confirm the charges have stopped.

## Stretch: React frontend

Only after week 10.

- Four screens: login, accounts, transfer, history. If a screen needs something the CLI never did, fix the API rather than working around it.
- Same API, same load balancer. The only backend change is the CORS origin.
- Static files in S3 behind CloudFront, in a new Terraform `frontend` module. CloudFront's certificate has to be in us-east-1.
- Choose how the browser holds the JWT: in memory (lost on refresh) or an httpOnly cookie with a refresh token (needs backend work). Write down why.
- Generate client types from the OpenAPI spec.
- TeamCity pipeline: `npm ci`, `npm test`, `npm run build`, sync to S3, invalidate the cache.
