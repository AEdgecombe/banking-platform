# Run once per AWS project, from a laptop, before anything else:
#   cd infra/bootstrap && terraform init && terraform apply
# Creates the S3 bucket that holds every other stack's Terraform state. Its own state stays
# local (terraform.tfstate here, git-ignored); losing it only means importing one bucket.

terraform {
  required_version = ">= 1.11"
  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
  }
}

variable "region" {
  description = "Your project's selected Region (AWS Settings > View all projects > Overview > Additional Info)."
  type        = string
}

provider "aws" {
  region = var.region
  default_tags {
    tags = { Project = "banking-platform", Stack = "bootstrap" }
  }
}

data "aws_caller_identity" "current" {}

# Account ID in the name keeps it globally unique without a random suffix.
resource "aws_s3_bucket" "state" {
  bucket = "banking-platform-tfstate-${data.aws_caller_identity.current.account_id}"

  lifecycle {
    prevent_destroy = true
  }
}

resource "aws_s3_bucket_versioning" "state" {
  bucket = aws_s3_bucket.state.id
  versioning_configuration {
    status = "Enabled"
  }
}

# SSE-S3 rather than a customer-managed KMS key: encrypted at rest either way; a CMK adds an
# audit trail of decrypts and your own rotation for about $1 a month.
# trivy:ignore:AVD-AWS-0132 SSE-S3 accepted for a single-user learning project
resource "aws_s3_bucket_server_side_encryption_configuration" "state" {
  bucket = aws_s3_bucket.state.id
  rule {
    apply_server_side_encryption_by_default {
      sse_algorithm = "AES256"
    }
  }
}

resource "aws_s3_bucket_public_access_block" "state" {
  bucket                  = aws_s3_bucket.state.id
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

resource "aws_s3_bucket_ownership_controls" "state" {
  bucket = aws_s3_bucket.state.id
  rule {
    object_ownership = "BucketOwnerEnforced"
  }
}

# State can hold sensitive values, so refuse anything that isn't TLS.
resource "aws_s3_bucket_policy" "state" {
  bucket = aws_s3_bucket.state.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Sid       = "DenyInsecureTransport"
      Effect    = "Deny"
      Principal = "*"
      Action    = "s3:*"
      Resource  = [aws_s3_bucket.state.arn, "${aws_s3_bucket.state.arn}/*"]
      Condition = { Bool = { "aws:SecureTransport" = "false" } }
    }]
  })
}

# Old state versions are kept 90 days, enough to roll back a bad apply.
resource "aws_s3_bucket_lifecycle_configuration" "state" {
  bucket = aws_s3_bucket.state.id
  rule {
    id     = "expire-old-versions"
    status = "Enabled"
    filter {}
    noncurrent_version_expiration {
      noncurrent_days = 90
    }
  }
}

output "state_bucket" {
  description = "Put this in infra/registry/backend.hcl and infra/envs/dev/backend.hcl."
  value       = aws_s3_bucket.state.bucket
}
