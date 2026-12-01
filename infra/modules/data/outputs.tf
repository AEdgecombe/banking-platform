output "db_identifier" {
  value = aws_db_instance.this.identifier
}

output "jdbc_url" {
  description = "sslmode=require because the parameter group forces TLS."
  value       = "jdbc:postgresql://${aws_db_instance.this.address}:${aws_db_instance.this.port}/${aws_db_instance.this.db_name}?sslmode=require"
}

output "db_secret_arn" {
  description = "RDS-managed secret holding username and password as JSON."
  value       = aws_db_instance.this.master_user_secret[0].secret_arn
}

output "redis_host" {
  value = aws_elasticache_replication_group.this.primary_endpoint_address
}

output "cache_cluster_id" {
  description = "For CloudWatch dashboards."
  value       = tolist(aws_elasticache_replication_group.this.member_clusters)[0]
}
