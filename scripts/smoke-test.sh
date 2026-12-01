#!/usr/bin/env bash
# After a deploy: register, log in, open an account, deposit, and check history and a
# notification arrive. Exits non-zero on the first thing that doesn't work.
#   scripts/smoke-test.sh https://<distribution>.cloudfront.net
set -euo pipefail

base="${1:?usage: $0 <base url>}"
user="smoke$(date +%s)$RANDOM"
pass="smoke-test-$(openssl rand -hex 8)"
json='Content-Type: application/json'

fail() { echo "SMOKE TEST FAILED: $*" >&2; exit 1; }
# Amounts are read as exact text (parse_float=str); errors go quiet because the retry loops handle them.
field() { python3 -c "import sys,json; print(json.load(sys.stdin, parse_float=str)$1)" 2>/dev/null; }

# Services can take a minute after a deploy; wait for the API to answer at all.
for _ in $(seq 1 30); do
  code=$(curl -s -o /dev/null -w '%{http_code}' -X POST -H "$json" -d '{}' "$base/api/auth/login") || true
  [ "$code" = "400" ] && break
  sleep 10
done

curl -sf -H "$json" -d "{\"username\":\"$user\",\"password\":\"$pass\"}" "$base/api/auth/register" >/dev/null \
  || fail "register"
token=$(curl -sf -H "$json" -d "{\"username\":\"$user\",\"password\":\"$pass\"}" "$base/api/auth/login" | field '["token"]') \
  || fail "login"
auth="Authorization: Bearer $token"

account=$(curl -sf -H "$json" -H "$auth" -d '{"ownerName":"Smoke test"}' "$base/api/accounts" | field '["id"]') \
  || fail "open account"
balance=$(curl -sf -H "$json" -H "$auth" -d '{"amount":"12.34"}' "$base/api/accounts/$account/deposits" | field '["balance"]') \
  || fail "deposit"
[ "$balance" = "12.34" ] || fail "balance after deposit was $balance, expected 12.34"

# History and notifications arrive through the outbox, usually within a second.
for _ in $(seq 1 20); do
  lines=$(curl -sf -H "$auth" "$base/api/accounts/$account/transactions" | field '.__len__()' || echo 0)
  notes=$(curl -sf -H "$auth" "$base/api/notifications" | field '.__len__()' || echo 0)
  [ "$lines" -ge 1 ] && [ "$notes" -ge 1 ] && { echo "Smoke test passed ($base)"; exit 0; }
  sleep 2
done
fail "history ($lines lines) or notification ($notes) did not arrive"
