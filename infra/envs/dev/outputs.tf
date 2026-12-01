output "url" {
  description = "Public address: BANKING_API_URL for the CLI, and the frontend."
  value       = module.edge.url
}

output "cluster_name" {
  value = module.app.cluster_name
}

output "service_names" {
  value = module.app.service_names
}

output "frontend_bucket" {
  value = module.frontend.bucket_name
}

output "distribution_id" {
  value = module.edge.distribution_id
}

output "db_identifier" {
  value = module.data.db_identifier
}

output "admin_password_secret_arn" {
  description = "aws secretsmanager get-secret-value --secret-id <this> to log in as admin."
  value       = module.app.admin_password_secret_arn
}

output "grafana_admin_password_secret_arn" {
  value = module.app.grafana_admin_password_secret_arn
}
