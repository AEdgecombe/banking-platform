# Banking Platform

A small banking backend built as three tiers: a Java CLI, a Spring Boot API, and PostgreSQL with Redis. It grows over ten weeks into microservices on AWS, deployed with Terraform and TeamCity and monitored in Grafana. The full plan is in [docs/roadmap.md](docs/roadmap.md).

**Current state:** weeks 1 to 4 are complete. You can open accounts, deposit, withdraw, transfer and view transaction history through the CLI or the REST API. Transfers are atomic and lock both accounts in a fixed order, so opposite transfers running at the same time cannot deadlock. The rules are specified by the `MoneyMovement` tests in [`AccountServiceTest`](api/src/test/java/com/example/service/AccountServiceTest.java).

## Running locally

```bash
docker compose up -d                       # PostgreSQL and Redis
mvn clean verify                           # unit + integration tests (needs Docker)
java -jar api/target/banking-api.jar       # API on :8080, Swagger UI at /swagger-ui.html
java -jar cli/target/banking-cli.jar       # CLI; set BANKING_API_URL to point elsewhere
```

## Architecture

Each tier only talks to the tier next to it. The CLI never touches the database.

![Current architecture: the Java CLI calls the Spring Boot API over HTTP/JSON; the API uses PostgreSQL over JDBC and Redis as a read-through cache; Prometheus scrapes /actuator/prometheus](docs/images/architecture-now.png)

Where it is heading (weeks 7 to 9):

![Target AWS architecture: the CLI reaches an Application Load Balancer in public subnets over HTTPS; four Spring Boot services on ECS and Prometheus with Grafana run in private app subnets; RDS PostgreSQL and ElastiCache Redis sit in private data subnets; Grafana reads RDS, Redis and ALB metrics from CloudWatch](docs/images/architecture-aws.png)

Diagram sources (Mermaid) are in [docs/diagrams](docs/diagrams).

Grafana never connects to RDS or Redis directly. It reads their health from CloudWatch, so the data tier only accepts traffic from the services.

