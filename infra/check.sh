#!/usr/bin/env bash
# Everything CI checks on the Terraform, runnable locally too:
#   infra/check.sh
# Needs no AWS credentials: stacks and modules are validated without a backend, and module
# tests run against mock providers.
set -euo pipefail
cd "$(dirname "$0")"

terraform fmt -check -recursive -diff

for stack in bootstrap registry envs/*/ modules/*/; do
  [ -d "$stack" ] || continue
  lock=$([ -f "$stack/.terraform.lock.hcl" ] && [[ $stack != modules/* ]] && echo readonly || echo update)
  terraform -chdir="$stack" init -backend=false -input=false -lockfile="$lock" >/dev/null
  # `test` validates too, and also works for modules that expect aliased providers.
  if [ -d "$stack/tests" ]; then
    echo "== test $stack"
    terraform -chdir="$stack" test -no-color
  else
    echo "== validate $stack"
    terraform -chdir="$stack" validate -no-color
  fi
done
