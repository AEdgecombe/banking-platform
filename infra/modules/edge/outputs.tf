output "url" {
  description = "The platform's public address. Point the CLI at it with BANKING_API_URL."
  value       = "https://${aws_cloudfront_distribution.this.domain_name}"
}

output "distribution_id" {
  description = "For cache invalidation after a frontend deploy."
  value       = aws_cloudfront_distribution.this.id
}
