# Infrastructure

Terraform for the AWS deployment. Everything runs in the project's selected Region, except the
CloudFront web ACL, which AWS requires in us-east-1. Check the Region in AWS Settings > View
all projects > Overview > Additional Info > Region.

```
bootstrap/     S3 bucket for Terraform state. Applied once per project; local state.
registry/      One ECR repository per image. Survives `destroy` of the environment.
envs/dev/      The environment: network, data, app, frontend, edge.
modules/       network, data, app, frontend, edge. Each has tests/ where it has rules to pin.
check.sh       fmt, validate and module tests: what TeamCity runs. No AWS access needed.
```

## How a request flows

```
browser / CLI --HTTPS--> CloudFront (+ WAF) --/api/*--> internal load balancer --> ECS tasks --> RDS, Valkey
                                            --else----> S3 (React build)
```

The load balancer has no public address: CloudFront reaches it as a
[VPC origin](https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/private-content-vpc-origins.html),
and its security group only accepts CloudFront's managed prefix list. So there is a single
public entry point, HTTPS works on the `*.cloudfront.net` address without owning a domain, and
WAF covers the API and the frontend together. The hop from CloudFront to the load balancer is
plain HTTP inside AWS; encrypting it needs a certificate for a name you own.

| Tier | Subnets (2 AZs) | Runs | Accepts |
|---|---|---|---|
| Public | 2 public | NAT gateway | nothing inbound |
| App | 2 private, out through NAT | internal load balancer, ECS tasks, Prometheus, Grafana | CloudFront (load balancer), load balancer (tasks) |
| Data | 2 private, no internet route | RDS PostgreSQL, ElastiCache Valkey | app tier only |

## Secrets

None are in the repo, in `.tfvars` or in Terraform state:

- RDS creates its own master password in Secrets Manager (`manage_master_user_password`).
- The JWT signing key, internal service token, admin password and Grafana password are
  generated during apply as ephemeral values and written with write-only arguments. To rotate
  one, bump its `*_version` in `modules/app/secrets.tf`.
- ECS injects them into containers at start; task definitions only hold their ARNs.

## First time in a project

```bash
cd infra/bootstrap
terraform init && terraform apply -var region=<your-region>
cp ../backend.hcl.example ../backend.hcl            # fill in the bucket name it printed

cd ../registry
terraform init -backend-config=../backend.hcl
terraform apply -var region=<your-region>
```

## Each session

```bash
# 1. Images, tagged with the current commit (clean working tree required)
mvn -B -DskipTests package
scripts/push-images.sh <your-region>

# 2. Environment (about 15 minutes, mostly RDS and CloudFront). All from the repo root.
cp infra/envs/dev/terraform.tfvars.example infra/envs/dev/terraform.tfvars   # first time only
terraform -chdir=infra/envs/dev init -backend-config=../../backend.hcl
terraform -chdir=infra/envs/dev plan -var image_tag="$(git rev-parse HEAD)" -out dev.tfplan  # read it
terraform -chdir=infra/envs/dev apply dev.tfplan

# 3. Prove it works
scripts/smoke-test.sh "$(terraform -chdir=infra/envs/dev output -raw url)"
BANKING_API_URL="$(terraform -chdir=infra/envs/dev output -raw url)" java -jar cli/target/banking-cli.jar

# 4. Tear down (registry and state bucket stay)
terraform -chdir=infra/envs/dev destroy
```

Admin password: `aws secretsmanager get-secret-value --secret-id banking-dev/admin-password`.
Grafana: `scripts/grafana-tunnel.sh <your-region>`, then http://localhost:3000.

### Check the data tier really is private

From a laptop, both of these should time out rather than connect:

```bash
nc -vz -w 5 "$(aws rds describe-db-instances --db-instance-identifier banking-dev \
  --query 'DBInstances[0].Endpoint.Address' --output text)" 5432
curl -m 5 "http://$(aws elbv2 describe-load-balancers --names banking-dev \
  --query 'LoadBalancers[0].DNSName' --output text)/api/accounts"
```

The database name resolves to a private 10.0.x.x address, which isn't routable from the
internet. The same goes for the internal load balancer.

## Cost while running

Roughly per hour in a typical Region: NAT gateway $0.045, six Fargate tasks about $0.15, RDS
and Valkey micro instances about $0.04, internal load balancer $0.025, plus WAF at $5 + $1 per
rule a month, prorated. A three-hour session comes to well under $2. Destroy at the end: the
NAT gateway alone is about $32 a month if left up.

## Local checks

```bash
infra/check.sh        # fmt, validate every root stack, run module tests on mock providers
```
