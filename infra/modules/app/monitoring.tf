# Prometheus and Grafana run as ECS tasks in the app subnets. Neither is exposed: open
# Grafana with scripts/grafana-tunnel.sh (SSM port forwarding through ECS Exec).
# Alerts: Grafana -> SNS topic -> email.

# trivy:ignore:AVD-AWS-0136 AWS-managed key is enough here; a CMK adds cost and a key policy
resource "aws_sns_topic" "alerts" {
  name              = "${var.name}-alerts"
  kms_master_key_id = "alias/aws/sns" # alerts can mention internal details; encrypt at rest
}

resource "aws_sns_topic_subscription" "email" {
  count     = var.alert_email == "" ? 0 : 1
  topic_arn = aws_sns_topic.alerts.arn
  protocol  = "email"
  endpoint  = var.alert_email # AWS emails a confirmation link first; alerts start after you click it
}

# Grafana reads CloudWatch (RDS, ElastiCache, load balancer), publishes alerts to SNS, and
# accepts ECS Exec sessions for the port-forwarding tunnel.
resource "aws_iam_role" "grafana" {
  name               = "${var.name}-grafana-task"
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_assume.json
}

data "aws_iam_policy_document" "grafana" {
  statement {
    sid = "ReadCloudWatchMetrics"
    actions = [
      "cloudwatch:GetMetricData",
      "cloudwatch:GetMetricStatistics",
      "cloudwatch:ListMetrics",
      "cloudwatch:DescribeAlarms",
      "tag:GetResources",
    ]
    resources = ["*"] # these read APIs don't support resource-level permissions
  }
  statement {
    sid       = "PublishAlerts"
    actions   = ["sns:Publish"]
    resources = [aws_sns_topic.alerts.arn]
  }
  statement {
    sid = "EcsExec"
    actions = [
      "ssmmessages:CreateControlChannel",
      "ssmmessages:CreateDataChannel",
      "ssmmessages:OpenControlChannel",
      "ssmmessages:OpenDataChannel",
    ]
    resources = ["*"]
  }
}

resource "aws_iam_role_policy" "grafana" {
  role   = aws_iam_role.grafana.id
  policy = data.aws_iam_policy_document.grafana.json
}

resource "aws_ecs_task_definition" "prometheus" {
  family                   = "${var.name}-prometheus"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = 256
  memory                   = 512
  execution_role_arn       = aws_iam_role.execution.arn
  task_role_arn            = aws_iam_role.service.arn

  container_definitions = jsonencode([{
    name         = "prometheus"
    image        = "${var.repository_urls["prometheus"]}:${var.image_tag}"
    essential    = true
    portMappings = [{ containerPort = 9090, protocol = "tcp" }]
    logConfiguration = {
      logDriver = "awslogs"
      options = {
        awslogs-group         = aws_cloudwatch_log_group.this["prometheus"].name
        awslogs-region        = var.region
        awslogs-stream-prefix = "ecs"
      }
    }
  }])
}

resource "aws_ecs_service" "prometheus" {
  name             = "prometheus"
  cluster          = aws_ecs_cluster.this.id
  task_definition  = aws_ecs_task_definition.prometheus.arn
  desired_count    = 1
  launch_type      = "FARGATE"
  platform_version = "1.4.0"

  network_configuration {
    subnets          = var.app_subnet_ids
    security_groups  = [var.app_security_group_id]
    assign_public_ip = false
  }

  service_registries {
    registry_arn = aws_service_discovery_service.this["prometheus"].arn
  }
}

resource "aws_ecs_task_definition" "grafana" {
  family                   = "${var.name}-grafana"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = 256
  memory                   = 512
  execution_role_arn       = aws_iam_role.execution.arn
  task_role_arn            = aws_iam_role.grafana.arn

  container_definitions = jsonencode([{
    name         = "grafana"
    image        = "${var.repository_urls["grafana"]}:${var.image_tag}"
    essential    = true
    portMappings = [{ containerPort = 3000, protocol = "tcp" }]
    environment = [
      { name = "GF_SECURITY_ADMIN_USER", value = "admin" },
      { name = "GF_USERS_ALLOW_SIGN_UP", value = "false" },
      { name = "PROMETHEUS_URL", value = "http://prometheus.${local.namespace}:9090" },
      { name = "AWS_REGION", value = var.region },
      { name = "ALERT_SNS_TOPIC_ARN", value = aws_sns_topic.alerts.arn },
      { name = "ALB_ARN_SUFFIX", value = aws_lb.this.arn_suffix },
    ]
    secrets = [
      { name = "GF_SECURITY_ADMIN_PASSWORD", valueFrom = aws_secretsmanager_secret.grafana_admin_password.arn },
    ]
    logConfiguration = {
      logDriver = "awslogs"
      options = {
        awslogs-group         = aws_cloudwatch_log_group.this["grafana"].name
        awslogs-region        = var.region
        awslogs-stream-prefix = "ecs"
      }
    }
  }])
}

resource "aws_ecs_service" "grafana" {
  name                   = "grafana"
  cluster                = aws_ecs_cluster.this.id
  task_definition        = aws_ecs_task_definition.grafana.arn
  desired_count          = 1
  launch_type            = "FARGATE"
  platform_version       = "1.4.0"
  enable_execute_command = true # needed for the SSM port-forwarding tunnel

  network_configuration {
    subnets          = var.app_subnet_ids
    security_groups  = [var.app_security_group_id]
    assign_public_ip = false
  }

  service_registries {
    registry_arn = aws_service_discovery_service.this["grafana"].arn
  }
}
