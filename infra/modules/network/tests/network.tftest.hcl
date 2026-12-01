# Runs against a mock AWS provider: no credentials, no cost. `terraform test` in this folder.
# Pins the tier rules from docs/roadmap.md so a later edit can't quietly loosen them.

mock_provider "aws" {
  override_data {
    target = data.aws_availability_zones.available
    values = { names = ["az-a", "az-b", "az-c"] }
  }
  # Real-looking ARNs, because the provider validates them.
  mock_resource "aws_cloudwatch_log_group" {
    defaults = { arn = "arn:aws:logs:eu-west-1:123456789012:log-group:flow" }
  }
  mock_resource "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::123456789012:role/flow" }
  }
}

variables {
  name = "test"
}

run "six_subnets_across_two_azs" {
  command = apply

  assert {
    condition     = distinct(aws_subnet.public[*].availability_zone) == tolist(["az-a", "az-b"])
    error_message = "Public subnets must cover two different AZs."
  }
  assert {
    condition     = distinct(aws_subnet.app[*].availability_zone) == tolist(["az-a", "az-b"])
    error_message = "App subnets must cover two different AZs."
  }
  assert {
    condition     = distinct(aws_subnet.data[*].availability_zone) == tolist(["az-a", "az-b"])
    error_message = "Data subnets must cover two different AZs."
  }
  assert {
    condition     = length(distinct(concat(aws_subnet.public[*].cidr_block, aws_subnet.app[*].cidr_block, aws_subnet.data[*].cidr_block))) == 6
    error_message = "Subnet ranges must not overlap."
  }
}

run "data_tier_has_no_way_out" {
  command = apply

  assert {
    condition     = length(aws_route_table.data.route) == 0
    error_message = "The data route table must have only the implicit local route."
  }
  assert {
    condition     = alltrue([for a in aws_route_table_association.data : a.route_table_id == aws_route_table.data.id])
    error_message = "Every data subnet must use the data route table."
  }
  assert {
    condition     = one(aws_route_table.app.route).nat_gateway_id == aws_nat_gateway.this.id
    error_message = "The app tier must reach the internet only through NAT."
  }
}

run "each_tier_only_accepts_the_one_in_front" {
  command = apply

  assert {
    condition     = aws_vpc_security_group_ingress_rule.alb_from_cloudfront.prefix_list_id == data.aws_ec2_managed_prefix_list.cloudfront.id && aws_vpc_security_group_ingress_rule.alb_from_cloudfront.cidr_ipv4 == null
    error_message = "The load balancer must accept CloudFront only, never a CIDR range."
  }
  assert {
    condition     = aws_vpc_security_group_ingress_rule.app_from_alb.referenced_security_group_id == aws_security_group.alb.id
    error_message = "The app tier must accept the load balancer."
  }
  assert {
    condition = alltrue([
      for r in [aws_vpc_security_group_ingress_rule.postgres_from_app, aws_vpc_security_group_ingress_rule.redis_from_app] :
      r.referenced_security_group_id == aws_security_group.app.id && r.cidr_ipv4 == null
    ])
    error_message = "The data tier must accept the app tier only."
  }
}
