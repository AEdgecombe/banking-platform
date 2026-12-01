#!/usr/bin/env bash
# Build every image and push it to ECR, tagged with the current git commit.
#   scripts/push-images.sh <region>
# Needs: AWS credentials, Docker, jars built (mvn -DskipTests package), infra/registry applied.
# Tags are immutable in ECR, so pushing the same commit twice fails on purpose.
set -euo pipefail

region="${1:?usage: $0 <region>}"
tag="$(git rev-parse HEAD)"
if [ -n "$(git status --porcelain)" ]; then
  echo "Working tree has uncommitted changes; the image would not match commit $tag" >&2
  exit 1
fi

account="$(aws sts get-caller-identity --query Account --output text)"
registry="${account}.dkr.ecr.${region}.amazonaws.com"
aws ecr get-login-password --region "$region" | docker login --username AWS --password-stdin "$registry"

for module in user-service account-service transaction-service notification-service; do
  image="${registry}/banking/${module}:${tag}"
  docker build --build-arg "MODULE=${module}" -t "$image" .
  docker push "$image"
done

for tool in prometheus grafana; do
  image="${registry}/banking/${tool}:${tag}"
  docker build -t "$image" "monitoring/${tool}"
  docker push "$image"
done

echo "Pushed tag ${tag}"
