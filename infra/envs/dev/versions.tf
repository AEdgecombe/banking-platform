terraform {
  required_version = ">= 1.11" # write-only arguments and ephemeral resources
  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
    tls = {
      source  = "hashicorp/tls"
      version = "~> 4.1"
    }
    random = {
      source  = "hashicorp/random"
      version = "~> 3.7"
    }
  }
  backend "s3" {
    key          = "envs/dev/terraform.tfstate"
    encrypt      = true
    use_lockfile = true
  }
}

provider "aws" {
  region = var.region
  default_tags {
    tags = { Project = "banking-platform", Stack = "dev" }
  }
}

# Only for the CloudFront web ACL, which AWS requires in us-east-1. Everything else stays in
# the project's own Region.
provider "aws" {
  alias  = "us_east_1"
  region = "us-east-1"
  default_tags {
    tags = { Project = "banking-platform", Stack = "dev" }
  }
}
