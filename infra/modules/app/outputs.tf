output "cluster_name" {
  value = aws_ecs_cluster.this.name
}

output "service_names" {
  value = keys(local.services)
}

output "alb_arn" {
  value = aws_lb.this.arn
}

output "alb_dns_name" {
  value = aws_lb.this.dns_name
}

output "alb_arn_suffix" {
  value = aws_lb.this.arn_suffix
}

output "target_group_arn_suffixes" {
  value = { for k, tg in aws_lb_target_group.this : k => tg.arn_suffix }
}

output "admin_password_secret_arn" {
  value = aws_secretsmanager_secret.admin_password.arn
}
