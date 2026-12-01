variable "name" {
  type = string
}

variable "region" {
  type = string
}

variable "vpc_id" {
  type = string
}

variable "app_subnet_ids" {
  type = list(string)
}

variable "alb_security_group_id" {
  type = string
}

variable "app_security_group_id" {
  type = string
}

variable "repository_urls" {
  description = "ECR repository URL per image name, from infra/registry."
  type        = map(string)
}

variable "image_tag" {
  description = "Image tag to run: the git commit SHA the pipeline built."
  type        = string
}

variable "desired_count" {
  description = "Tasks per service. 2 spreads each service across both AZs."
  type        = number
  default     = 1
}

variable "jdbc_url" {
  type = string
}

variable "db_secret_arn" {
  type = string
}

variable "redis_host" {
  type = string
}

variable "alert_email" {
  description = "Where Grafana alerts go (via SNS). Leave empty to skip the email subscription."
  type        = string
  default     = ""
}

variable "log_retention_days" {
  type    = number
  default = 14
}
