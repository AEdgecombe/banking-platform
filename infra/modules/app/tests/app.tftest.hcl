# Mock providers: no credentials, no cost. `terraform test` in this folder.

mock_provider "aws" {
  mock_data "aws_caller_identity" {
    defaults = { account_id = "123456789012" }
  }
  mock_data "aws_iam_policy_document" {
    defaults = { json = "{}" }
  }
  mock_resource "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::123456789012:role/test" }
  }
  mock_resource "aws_secretsmanager_secret" {
    defaults = { arn = "arn:aws:secretsmanager:eu-west-1:123456789012:secret:test" }
  }
  mock_resource "aws_cloudwatch_log_group" {
    defaults = { arn = "arn:aws:logs:eu-west-1:123456789012:log-group:test" }
  }
  mock_resource "aws_lb" {
    defaults = { arn = "arn:aws:elasticloadbalancing:eu-west-1:123456789012:loadbalancer/app/test/1" }
  }
  mock_resource "aws_lb_target_group" {
    defaults = { arn = "arn:aws:elasticloadbalancing:eu-west-1:123456789012:targetgroup/test/1" }
  }
  mock_resource "aws_lb_listener" {
    defaults = { arn = "arn:aws:elasticloadbalancing:eu-west-1:123456789012:listener/app/test/1/1" }
  }
  mock_resource "aws_service_discovery_service" {
    defaults = { arn = "arn:aws:servicediscovery:eu-west-1:123456789012:service/srv-test" }
  }
  mock_resource "aws_sns_topic" {
    defaults = { arn = "arn:aws:sns:eu-west-1:123456789012:alerts" }
  }
  mock_resource "aws_ecs_task_definition" {
    defaults = { arn = "arn:aws:ecs:eu-west-1:123456789012:task-definition/test:1" }
  }
}
mock_provider "tls" {}
mock_provider "random" {}

variables {
  name                  = "test"
  region                = "eu-west-1"
  vpc_id                = "vpc-test"
  app_subnet_ids        = ["subnet-a", "subnet-b"]
  alb_security_group_id = "sg-alb"
  app_security_group_id = "sg-app"
  repository_urls = {
    for s in ["user-service", "account-service", "transaction-service", "notification-service", "grafana", "prometheus"] :
    s => "123456789012.dkr.ecr.eu-west-1.amazonaws.com/banking/${s}"
  }
  image_tag     = "abc123"
  jdbc_url      = "jdbc:postgresql://db:5432/banking?sslmode=require"
  db_secret_arn = "arn:aws:secretsmanager:eu-west-1:123456789012:secret:rds"
  redis_host    = "cache.internal"
}

run "load_balancer_is_internal" {
  command = plan

  assert {
    condition     = aws_lb.this.internal
    error_message = "The load balancer must stay internal; CloudFront is the only public entry."
  }
}

run "every_service_is_routed_and_history_wins" {
  command = plan

  assert {
    condition     = length(aws_lb_listener_rule.this) == 4
    error_message = "Each of the four services needs a listener rule."
  }
  # /api/accounts/*/transactions also matches /api/accounts/*, so its rule must come first.
  assert {
    condition     = aws_lb_listener_rule.this["transaction-service"].priority < aws_lb_listener_rule.this["account-service"].priority
    error_message = "The transaction-history rule must beat the broader accounts rule."
  }
  assert {
    condition     = !anytrue([for r in local.services : anytrue([for p in r.paths : !startswith(p, "/api/")])])
    error_message = "Only /api paths may be routed; /internal and /.well-known stay private."
  }
}

run "images_are_pinned_and_secrets_stay_out_of_task_definitions" {
  command = apply

  assert {
    condition     = alltrue([for t in aws_ecs_task_definition.service : endswith(jsondecode(t.container_definitions)[0].image, ":abc123")])
    error_message = "Services must run the exact commit tag, never latest."
  }
  assert {
    condition = alltrue([
      for t in aws_ecs_task_definition.service : length(setintersection(
        [for e in jsondecode(t.container_definitions)[0].environment : e.name],
        ["DB_PASSWORD", "BANKING_JWT_PRIVATE_KEY", "BANKING_INTERNAL_TOKEN", "BANKING_ADMIN_PASSWORD"]
      )) == 0
    ])
    error_message = "Secrets must come from Secrets Manager, not plain environment variables."
  }
  assert {
    condition     = alltrue([for s in aws_ecs_service.service : !s.network_configuration[0].assign_public_ip])
    error_message = "Tasks must not get public addresses."
  }
}

run "alert_email_is_optional" {
  command = plan

  assert {
    condition     = length(aws_sns_topic_subscription.email) == 0
    error_message = "No email subscription without an address."
  }
}
