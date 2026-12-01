data "aws_caller_identity" "current" {}

locals {
  namespace = "banking.internal"
  internal  = { for s in keys(local.services) : s => "http://${s}.${local.namespace}:8080" }

  common_env = {
    DB_URL                   = var.jdbc_url
    BANKING_JWT_JWK_SET_URI  = "${local.internal["user-service"]}/.well-known/jwks.json"
    TRANSACTION_SERVICE_URL  = local.internal["transaction-service"]
    NOTIFICATION_SERVICE_URL = local.internal["notification-service"]
    # Spring Boot honours this so log lines and metrics have the real address, not a random one
    SERVER_FORWARD_HEADERS_STRATEGY = "framework"
  }

  common_secrets = {
    DB_USERNAME            = "${var.db_secret_arn}:username::"
    DB_PASSWORD            = "${var.db_secret_arn}:password::"
    BANKING_INTERNAL_TOKEN = aws_secretsmanager_secret.internal_token.arn
  }

  # Path rules match gateway/nginx.conf; lower priority number wins.
  services = {
    "user-service" = {
      paths    = ["/api/auth/*"]
      priority = 10
      env      = { BANKING_ADMIN_USERNAME = "admin" }
      secrets = {
        BANKING_JWT_PRIVATE_KEY = aws_secretsmanager_secret.jwt_private_key.arn
        BANKING_ADMIN_PASSWORD  = aws_secretsmanager_secret.admin_password.arn
      }
    }
    "transaction-service" = {
      paths    = ["/api/accounts/*/transactions"]
      priority = 20
      env      = {}
      secrets  = {}
    }
    "notification-service" = {
      paths    = ["/api/notifications", "/api/notifications/*"]
      priority = 30
      env      = {}
      secrets  = {}
    }
    "account-service" = {
      paths    = ["/api/accounts", "/api/accounts/*", "/api/transfers"]
      priority = 40
      env      = { REDIS_HOST = var.redis_host, REDIS_SSL = "true" }
      secrets  = {}
    }
  }
}

resource "aws_ecs_cluster" "this" {
  name = var.name
  setting {
    name  = "containerInsights"
    value = "disabled" # Prometheus and Grafana cover the service metrics; saves the extra cost
  }
}

resource "aws_ecs_cluster_capacity_providers" "this" {
  cluster_name       = aws_ecs_cluster.this.name
  capacity_providers = ["FARGATE"]
  default_capacity_provider_strategy {
    capacity_provider = "FARGATE"
    weight            = 1
  }
}

# Private DNS so services find each other as <name>.banking.internal without going out
# through the load balancer.
resource "aws_service_discovery_private_dns_namespace" "this" {
  name = local.namespace
  vpc  = var.vpc_id
}

resource "aws_service_discovery_service" "this" {
  for_each = toset(concat(keys(local.services), ["prometheus", "grafana"]))
  name     = each.key
  dns_config {
    namespace_id   = aws_service_discovery_private_dns_namespace.this.id
    routing_policy = "MULTIVALUE"
    dns_records {
      type = "A"
      ttl  = 10
    }
  }
  # ECS reports task health to Cloud Map, so unhealthy tasks drop out of DNS.
  health_check_custom_config {}
}

resource "aws_cloudwatch_log_group" "this" {
  for_each          = toset(concat(keys(local.services), ["prometheus", "grafana"]))
  name              = "/ecs/${var.name}/${each.key}"
  retention_in_days = var.log_retention_days
}

# --- IAM -----------------------------------------------------------------------------------

data "aws_iam_policy_document" "ecs_tasks_assume" {
  statement {
    actions = ["sts:AssumeRole"]
    principals {
      type        = "Service"
      identifiers = ["ecs-tasks.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [data.aws_caller_identity.current.account_id]
    }
    condition {
      test     = "ArnLike"
      variable = "aws:SourceArn"
      values   = ["arn:aws:ecs:${var.region}:${data.aws_caller_identity.current.account_id}:*"]
    }
  }
}

# Used by Fargate itself to start tasks: pull images, write logs, read only our secrets.
resource "aws_iam_role" "execution" {
  name               = "${var.name}-ecs-execution"
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_assume.json
}

data "aws_iam_policy_document" "execution" {
  statement {
    actions   = ["ecr:GetAuthorizationToken"]
    resources = ["*"] # can't be scoped to a repository
  }
  statement {
    actions = ["ecr:BatchGetImage", "ecr:GetDownloadUrlForLayer", "ecr:BatchCheckLayerAvailability"]
    resources = [for url in values(var.repository_urls) :
    "arn:aws:ecr:${var.region}:${data.aws_caller_identity.current.account_id}:repository/${join("/", slice(split("/", url), 1, length(split("/", url))))}"]
  }
  statement {
    actions   = ["logs:CreateLogStream", "logs:PutLogEvents"]
    resources = [for g in aws_cloudwatch_log_group.this : "${g.arn}:*"]
  }
  statement {
    actions = ["secretsmanager:GetSecretValue"]
    resources = [
      var.db_secret_arn,
      aws_secretsmanager_secret.jwt_private_key.arn,
      aws_secretsmanager_secret.internal_token.arn,
      aws_secretsmanager_secret.admin_password.arn,
      aws_secretsmanager_secret.grafana_admin_password.arn,
    ]
  }
}

resource "aws_iam_role_policy" "execution" {
  role   = aws_iam_role.execution.id
  policy = data.aws_iam_policy_document.execution.json
}

# The services themselves call no AWS APIs, so their task role has no permissions.
resource "aws_iam_role" "service" {
  name               = "${var.name}-service-task"
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_assume.json
}

# --- Internal load balancer ----------------------------------------------------------------

# Internal: no public address. CloudFront reaches it as a VPC origin.
resource "aws_lb" "this" {
  name                       = var.name
  internal                   = true
  load_balancer_type         = "application"
  subnets                    = var.app_subnet_ids
  security_groups            = [var.alb_security_group_id]
  drop_invalid_header_fields = true
  idle_timeout               = 30
}

resource "aws_lb_target_group" "this" {
  for_each             = local.services
  name                 = substr("${var.name}-${replace(each.key, "-service", "")}", 0, 32)
  port                 = 8080
  protocol             = "HTTP"
  target_type          = "ip"
  vpc_id               = var.vpc_id
  deregistration_delay = 30

  health_check {
    path                = "/actuator/health"
    matcher             = "200"
    interval            = 15
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }
}

# Plain HTTP on purpose: the load balancer is internal and only CloudFront (VPC origin) can
# reach it; TLS ends at CloudFront. Encrypting this hop needs a certificate for an internal
# name, i.e. a private CA or a domain you own.
# trivy:ignore:AVD-AWS-0054 internal-only listener behind CloudFront VPC origin
resource "aws_lb_listener" "http" {
  load_balancer_arn = aws_lb.this.arn
  port              = 80
  protocol          = "HTTP" # TLS ends at CloudFront; this hop stays inside the VPC

  default_action {
    type = "fixed-response"
    fixed_response {
      content_type = "application/json"
      status_code  = "404"
      message_body = jsonencode({ code = "NOT_FOUND", message = "Not Found", field = null })
    }
  }
}

resource "aws_lb_listener_rule" "this" {
  for_each     = local.services
  listener_arn = aws_lb_listener.http.arn
  priority     = each.value.priority

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.this[each.key].arn
  }

  condition {
    path_pattern {
      values = each.value.paths
    }
  }
}

# --- Services ------------------------------------------------------------------------------

resource "aws_ecs_task_definition" "service" {
  for_each                 = local.services
  family                   = "${var.name}-${each.key}"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = 512
  memory                   = 1024
  execution_role_arn       = aws_iam_role.execution.arn
  task_role_arn            = aws_iam_role.service.arn

  runtime_platform {
    operating_system_family = "LINUX"
    cpu_architecture        = "X86_64"
  }

  container_definitions = jsonencode([{
    name         = each.key
    image        = "${var.repository_urls[each.key]}:${var.image_tag}"
    essential    = true
    portMappings = [{ containerPort = 8080, protocol = "tcp" }]
    stopTimeout  = 60 # let the outbox relay and in-flight requests finish

    environment = [for k, v in merge(local.common_env, each.value.env) : { name = k, value = v }]
    secrets     = [for k, v in merge(local.common_secrets, each.value.secrets) : { name = k, valueFrom = v }]

    healthCheck = {
      command     = ["CMD-SHELL", "wget -qO- http://localhost:8080/actuator/health | grep -q UP || exit 1"]
      interval    = 15
      timeout     = 5
      retries     = 3
      startPeriod = 90
    }

    logConfiguration = {
      logDriver = "awslogs"
      options = {
        awslogs-group         = aws_cloudwatch_log_group.this[each.key].name
        awslogs-region        = var.region
        awslogs-stream-prefix = "ecs"
      }
    }
  }])
}

resource "aws_ecs_service" "service" {
  for_each         = local.services
  name             = each.key
  cluster          = aws_ecs_cluster.this.id
  task_definition  = aws_ecs_task_definition.service[each.key].arn
  desired_count    = var.desired_count
  launch_type      = "FARGATE"
  platform_version = "1.4.0"

  # Spring Boot takes a while to start; don't let the load balancer kill it first.
  health_check_grace_period_seconds = 120
  propagate_tags                    = "SERVICE"

  # A deployment that never gets healthy is rolled back to the last working task definition.
  deployment_circuit_breaker {
    enable   = true
    rollback = true
  }
  deployment_minimum_healthy_percent = 100
  deployment_maximum_percent         = 200

  network_configuration {
    subnets          = var.app_subnet_ids
    security_groups  = [var.app_security_group_id]
    assign_public_ip = false
  }

  load_balancer {
    target_group_arn = aws_lb_target_group.this[each.key].arn
    container_name   = each.key
    container_port   = 8080
  }

  service_registries {
    registry_arn = aws_service_discovery_service.this[each.key].arn
  }

  depends_on = [aws_lb_listener_rule.this, aws_iam_role_policy.execution]
}
