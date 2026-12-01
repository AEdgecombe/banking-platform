# Container registries. Kept separate from envs/dev so `terraform destroy` at the end of a
# session doesn't delete pushed images (they cost cents a month to store).
#   terraform init -backend-config=../backend.hcl && terraform apply

terraform {
  required_version = ">= 1.11"
  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
  }
  backend "s3" {
    key          = "registry/terraform.tfstate"
    encrypt      = true
    use_lockfile = true # S3-native state locking, no DynamoDB table needed
  }
}

variable "region" {
  description = "Your project's selected Region."
  type        = string
}

provider "aws" {
  region = var.region
  default_tags {
    tags = { Project = "banking-platform", Stack = "registry" }
  }
}

locals {
  repositories = toset([
    "user-service",
    "account-service",
    "transaction-service",
    "notification-service",
    "grafana",
    "prometheus",
  ])
}

resource "aws_ecr_repository" "this" {
  for_each = local.repositories
  name     = "banking/${each.key}"

  # Tags are commit SHAs and never reused, so a tag can't be swapped for a different image.
  image_tag_mutability = "IMMUTABLE"

  image_scanning_configuration {
    scan_on_push = true
  }

  encryption_configuration {
    encryption_type = "AES256"
  }
}

# Keep the last 20 images per repository; drop untagged layers after a day.
resource "aws_ecr_lifecycle_policy" "this" {
  for_each   = aws_ecr_repository.this
  repository = each.value.name
  policy = jsonencode({
    rules = [
      {
        rulePriority = 1
        description  = "Expire untagged images after 1 day"
        selection    = { tagStatus = "untagged", countType = "sinceImagePushed", countUnit = "days", countNumber = 1 }
        action       = { type = "expire" }
      },
      {
        rulePriority = 2
        description  = "Keep the 20 most recent images"
        selection    = { tagStatus = "any", countType = "imageCountMoreThan", countNumber = 20 }
        action       = { type = "expire" }
      },
    ]
  })
}

output "repository_urls" {
  value = { for name, repo in aws_ecr_repository.this : name => repo.repository_url }
}

output "registry" {
  description = "For docker login: <account>.dkr.ecr.<region>.amazonaws.com"
  value       = split("/", aws_ecr_repository.this["user-service"].repository_url)[0]
}
