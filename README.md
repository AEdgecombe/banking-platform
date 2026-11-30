# Banking Platform

A small banking backend in three tiers: a Java CLI, a Spring Boot API, and PostgreSQL with Redis. Over ten weeks it turns into microservices on AWS, built by TeamCity, deployed with Terraform and watched in Grafana. The plan is in [docs/roadmap.md](docs/roadmap.md).

Weeks 1 to 4 are done. From the CLI or the REST API you can open accounts, deposit, withdraw, transfer and see transaction history. Every API call except register and login needs a token from `POST /api/auth/login`. The money rules live in `AccountService`, and the `MoneyMovement` tests in [`AccountServiceTest`](api/src/test/java/com/example/service/AccountServiceTest.java) spell them out.

## Run it

You need JDK 21, Maven and Docker.

```bash
cp .env.example .env                   # then set BANKING_JWT_SECRET (openssl rand -base64 48)
docker compose up -d                   # PostgreSQL and Redis
mvn clean verify                       # all tests; integration tests start their own containers
set -a; . ./.env; set +a               # load the settings into this shell
java -jar api/target/banking-api.jar   # API on :8080, Swagger UI at /swagger-ui.html
java -jar cli/target/banking-cli.jar   # log in or register first; BANKING_API_URL if not localhost:8080
```

## CI

TeamCity runs `mvn clean verify` on every push. A nightly "Security scan" build runs gitleaks over the git history and OWASP Dependency-Check over the dependencies (`mvn -Psecurity-scan -DskipTests verify`, needs `NVD_API_KEY`). The pipeline is defined in [.teamcity/settings.kts](.teamcity/settings.kts). To run the server and agent locally:

```bash
docker compose -f ci/teamcity/docker-compose.yml up -d   # then open http://localhost:8111
```

## Architecture

Each tier only talks to the one next to it, so the CLI never touches the database.

![Current architecture: the Java CLI calls the Spring Boot API over HTTP/JSON; the API uses PostgreSQL over JDBC and Redis as a read-through cache; Prometheus scrapes /actuator/prometheus](docs/images/architecture-now.png)

Where it's heading in weeks 7 to 9:

![Target AWS architecture: the CLI reaches an Application Load Balancer in public subnets over HTTPS; four Spring Boot services on ECS and Prometheus with Grafana run in private app subnets; RDS PostgreSQL and ElastiCache Redis sit in private data subnets; Grafana reads RDS, Redis and ALB metrics from CloudWatch](docs/images/architecture-aws.png)

Grafana never connects to RDS or Redis. It reads their metrics from CloudWatch, so the data tier only accepts traffic from the services. The Mermaid sources for both diagrams are in [docs/diagrams](docs/diagrams).
