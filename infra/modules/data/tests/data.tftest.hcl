# Mock AWS provider: no credentials, no cost. `terraform test` in this folder.

mock_provider "aws" {
  override_resource {
    target = aws_db_instance.this
    values = {
      address            = "db.internal"
      port               = 5432
      master_user_secret = [{ secret_arn = "arn:aws:secretsmanager:eu-west-1:123456789012:secret:rds", kms_key_id = "", secret_status = "active" }]
    }
  }
  override_resource {
    target = aws_elasticache_replication_group.this
    values = { member_clusters = ["test-001"] }
  }
}

variables {
  name              = "test"
  subnet_ids        = ["subnet-a", "subnet-b"]
  security_group_id = "sg-data"
}

run "database_is_private_and_encrypted" {
  command = apply

  assert {
    condition     = aws_db_instance.this.publicly_accessible == false
    error_message = "The database must never get a public address."
  }
  assert {
    condition     = aws_db_instance.this.storage_encrypted && aws_db_instance.this.manage_master_user_password
    error_message = "Storage must be encrypted and RDS must own the password."
  }
  assert {
    condition     = one([for p in aws_db_parameter_group.this.parameter : p.value if p.name == "rds.force_ssl"]) == "1"
    error_message = "TLS must be mandatory for database connections."
  }
  assert {
    condition     = endswith(output.jdbc_url, "?sslmode=require")
    error_message = "Services must connect with sslmode=require."
  }
}

run "cache_is_encrypted" {
  command = apply

  assert {
    condition     = aws_elasticache_replication_group.this.transit_encryption_enabled && aws_elasticache_replication_group.this.at_rest_encryption_enabled
    error_message = "The cache must be encrypted in transit and at rest."
  }
}

run "dev_teardown_skips_the_final_snapshot" {
  command = plan

  assert {
    condition     = aws_db_instance.this.skip_final_snapshot && !aws_db_instance.this.deletion_protection
    error_message = "By default dev must destroy cleanly."
  }
}

run "protected_database_keeps_a_final_snapshot" {
  command = plan
  variables {
    deletion_protection = true
  }

  assert {
    condition     = !aws_db_instance.this.skip_final_snapshot
    error_message = "A protected database must keep a final snapshot."
  }
}
