# Private bucket for the React build. Only the CloudFront distribution can read it (the
# bucket policy lives in the edge module, which knows the distribution's ARN).

resource "aws_s3_bucket" "this" {
  bucket        = var.bucket_name
  force_destroy = true # only build output lives here; the pipeline re-uploads it
}

resource "aws_s3_bucket_public_access_block" "this" {
  bucket                  = aws_s3_bucket.this.id
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

resource "aws_s3_bucket_ownership_controls" "this" {
  bucket = aws_s3_bucket.this.id
  rule {
    object_ownership = "BucketOwnerEnforced"
  }
}

# The bucket only holds the public JavaScript bundle, so SSE-S3 is plenty.
# trivy:ignore:AVD-AWS-0132 public build output, no sensitive data
resource "aws_s3_bucket_server_side_encryption_configuration" "this" {
  bucket = aws_s3_bucket.this.id
  rule {
    apply_server_side_encryption_by_default {
      sse_algorithm = "AES256"
    }
  }
}
