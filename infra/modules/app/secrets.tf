# App secrets. The values are generated during apply as ephemeral values and written with
# write-only arguments, so they never appear in Terraform state or plan output. Bump the
# *_version local to rotate one; running tasks pick it up on their next deployment.

locals {
  jwt_key_version        = 1
  internal_token_version = 1
  admin_password_version = 1
  grafana_admin_version  = 1
}

ephemeral "tls_private_key" "jwt" {
  algorithm = "RSA"
  rsa_bits  = 2048
}

ephemeral "random_password" "internal_token" {
  length  = 48
  special = false
}

ephemeral "random_password" "admin" {
  length  = 24
  special = false
}

ephemeral "random_password" "grafana_admin" {
  length  = 24
  special = false
}

resource "aws_secretsmanager_secret" "jwt_private_key" {
  name                    = "${var.name}/jwt-private-key"
  description             = "user-service token signing key (PKCS#8 PEM)"
  recovery_window_in_days = 0 # dev is destroyed every session; allow immediate re-create
}

resource "aws_secretsmanager_secret_version" "jwt_private_key" {
  secret_id                = aws_secretsmanager_secret.jwt_private_key.id
  secret_string_wo         = ephemeral.tls_private_key.jwt.private_key_pem_pkcs8
  secret_string_wo_version = local.jwt_key_version
}

resource "aws_secretsmanager_secret" "internal_token" {
  name                    = "${var.name}/internal-token"
  description             = "Shared token for service-to-service /internal calls"
  recovery_window_in_days = 0
}

resource "aws_secretsmanager_secret_version" "internal_token" {
  secret_id                = aws_secretsmanager_secret.internal_token.id
  secret_string_wo         = ephemeral.random_password.internal_token.result
  secret_string_wo_version = local.internal_token_version
}

resource "aws_secretsmanager_secret" "admin_password" {
  name                    = "${var.name}/admin-password"
  description             = "Password of the bootstrap 'admin' user"
  recovery_window_in_days = 0
}

resource "aws_secretsmanager_secret_version" "admin_password" {
  secret_id                = aws_secretsmanager_secret.admin_password.id
  secret_string_wo         = ephemeral.random_password.admin.result
  secret_string_wo_version = local.admin_password_version
}

resource "aws_secretsmanager_secret" "grafana_admin_password" {
  name                    = "${var.name}/grafana-admin-password"
  description             = "Grafana 'admin' password"
  recovery_window_in_days = 0
}

resource "aws_secretsmanager_secret_version" "grafana_admin_password" {
  secret_id                = aws_secretsmanager_secret.grafana_admin_password.id
  secret_string_wo         = ephemeral.random_password.grafana_admin.result
  secret_string_wo_version = local.grafana_admin_version
}
