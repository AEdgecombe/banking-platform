# The whole dev environment. Build order: network, data, app, edge.
# Torn down at the end of every session with `terraform destroy`.

locals {
  name = "banking-dev"
}

data "aws_caller_identity" "current" {}

data "aws_ecr_repository" "this" {
  for_each = toset(["user-service", "account-service", "transaction-service", "notification-service", "grafana", "prometheus"])
  name     = "banking/${each.key}"
}

module "network" {
  source = "../../modules/network"
  name   = local.name
}

module "data" {
  source            = "../../modules/data"
  name              = local.name
  subnet_ids        = module.network.data_subnet_ids
  security_group_id = module.network.data_security_group_id
  multi_az          = var.db_multi_az
}

module "app" {
  source                = "../../modules/app"
  name                  = local.name
  region                = var.region
  vpc_id                = module.network.vpc_id
  app_subnet_ids        = module.network.app_subnet_ids
  alb_security_group_id = module.network.alb_security_group_id
  app_security_group_id = module.network.app_security_group_id
  repository_urls       = { for k, r in data.aws_ecr_repository.this : k => r.repository_url }
  image_tag             = var.image_tag
  desired_count         = var.desired_count
  jdbc_url              = module.data.jdbc_url
  db_secret_arn         = module.data.db_secret_arn
  redis_host            = module.data.redis_host
  alert_email           = var.alert_email
}

module "frontend" {
  source      = "../../modules/frontend"
  bucket_name = "${local.name}-frontend-${data.aws_caller_identity.current.account_id}"
}

module "edge" {
  source = "../../modules/edge"
  providers = {
    aws           = aws
    aws.us_east_1 = aws.us_east_1
  }
  name                        = local.name
  alb_arn                     = module.app.alb_arn
  alb_dns_name                = module.app.alb_dns_name
  bucket_name                 = module.frontend.bucket_name
  bucket_arn                  = module.frontend.bucket_arn
  bucket_regional_domain_name = module.frontend.bucket_regional_domain_name
}
