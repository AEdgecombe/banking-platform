# Mock providers: no credentials, no cost. `terraform test` in this folder.

mock_provider "aws" {
  mock_resource "aws_cloudfront_distribution" {
    defaults = { arn = "arn:aws:cloudfront::123456789012:distribution/TEST" }
  }
  mock_resource "aws_cloudfront_function" {
    defaults = { arn = "arn:aws:cloudfront::123456789012:function/test-spa-rewrite" }
  }
}
mock_provider "aws" {
  alias = "us_east_1"
  mock_resource "aws_wafv2_web_acl" {
    defaults = { arn = "arn:aws:wafv2:us-east-1:123456789012:global/webacl/test/1" }
  }
}

variables {
  name                        = "test"
  alb_arn                     = "arn:aws:elasticloadbalancing:eu-west-1:123456789012:loadbalancer/app/test/1"
  alb_dns_name                = "internal-test.eu-west-1.elb.amazonaws.com"
  bucket_name                 = "test-frontend"
  bucket_arn                  = "arn:aws:s3:::test-frontend"
  bucket_regional_domain_name = "test-frontend.s3.eu-west-1.amazonaws.com"
}

run "api_is_https_only_and_never_cached" {
  command = plan

  assert {
    condition     = one([for b in aws_cloudfront_distribution.this.ordered_cache_behavior : b.viewer_protocol_policy if b.path_pattern == "/api/*"]) == "https-only"
    error_message = "The API must refuse plain HTTP rather than redirect it (a redirect would leak the token)."
  }
  assert {
    condition     = aws_cloudfront_cache_policy.api.max_ttl <= 1 && contains(aws_cloudfront_cache_policy.api.parameters_in_cache_key_and_forwarded_to_origin[0].headers_config[0].headers[0].items, "Authorization")
    error_message = "API responses must stay per-user and effectively uncached."
  }
}

run "waf_is_global_and_rate_limits_login" {
  command = plan

  assert {
    condition     = aws_wafv2_web_acl.this.scope == "CLOUDFRONT"
    error_message = "The web ACL must be CLOUDFRONT-scoped (us-east-1)."
  }
  assert {
    condition     = one([for r in aws_wafv2_web_acl.this.rule : r.statement[0].rate_based_statement[0].limit if r.name == "rate-login"]) <= 50
    error_message = "Login attempts must be rate-limited per IP."
  }
}

run "only_this_distribution_reads_the_bucket" {
  command = apply

  assert {
    condition     = jsondecode(aws_s3_bucket_policy.frontend.policy).Statement[0].Condition.StringEquals["AWS:SourceArn"] == aws_cloudfront_distribution.this.arn
    error_message = "The bucket must be readable by this distribution only."
  }
}
