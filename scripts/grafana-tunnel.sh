#!/usr/bin/env bash
# Open Grafana on http://localhost:3000 through SSM port forwarding into its ECS task.
# Grafana has no public address. Needs the AWS CLI and the Session Manager plugin.
#   scripts/grafana-tunnel.sh <region> [cluster]
set -euo pipefail

region="${1:?usage: $0 <region> [cluster]}"
cluster="${2:-banking-dev}"

task_arn=$(aws ecs list-tasks --region "$region" --cluster "$cluster" --service-name grafana \
  --query 'taskArns[0]' --output text)
[ "$task_arn" != "None" ] || { echo "No running Grafana task in $cluster" >&2; exit 1; }
task_id="${task_arn##*/}"
runtime_id=$(aws ecs describe-tasks --region "$region" --cluster "$cluster" --tasks "$task_arn" \
  --query "tasks[0].containers[?name=='grafana'].runtimeId | [0]" --output text)

echo "Grafana: http://localhost:3000  (user admin, password in Secrets Manager: banking-dev/grafana-admin-password)"
aws ssm start-session --region "$region" \
  --target "ecs:${cluster}_${task_id}_${runtime_id}" \
  --document-name AWS-StartPortForwardingSession \
  --parameters '{"portNumber":["3000"],"localPortNumber":["3000"]}'
