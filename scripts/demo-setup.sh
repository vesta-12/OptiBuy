#!/usr/bin/env bash
# Q-02: accounts for the live demo, made against a RUNNING stand (compose.yaml, see docs/DEMO_SCRIPT.md).
#
# Makes, and only if missing (safe to run again):
#   - an operator user (staff_member OPERATOR granted by SQL, backend/README.md "Granting an operator");
#   - a café user + organization + one branch in a delivery zone of Almaty;
#   - a supplier user + organization + profile, VERIFIED and published by SQL ("Publishing a supplier").
# The demo base itself (products, DEMO suppliers) comes from SPRING_PROFILES_ACTIVE=demo, not from here.
#
# Passwords are random and made here at run time; they are kept only in .demo-credentials next to this
# script (git-ignored, mode 600) so that a second run reuses the accounts instead of registering again
# (registration is limited to 10 per hour per address). Delete the file only together with the accounts.
#
# D-42: registration is closed by default, so this script needs REGISTRATION_OPEN=true in .env of the local stand. Without it use
# DEMO_ACCOUNTS_PASSWORD (two cafes and two suppliers) and ADMIN_EMAIL / ADMIN_PASSWORD, made by the backend at start-up.
#
# Usage:   scripts/demo-setup.sh
# Env:     BASE_URL   stand address (default http://localhost:3000)
#          COMPOSE    how to call compose (default "docker compose"); for a second stand: "docker compose -p q02"
#          PG_USER / PG_DB   database role and name (default: read from .env, else optibuy / optibuy)
#          DEMO_DOMAIN       e-mail domain (default optibuy.local)
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
BASE_URL="${BASE_URL:-http://localhost:3000}"
COMPOSE="${COMPOSE:-docker compose}"
DOMAIN="${DEMO_DOMAIN:-optibuy.local}"
CRED_FILE="$HERE/.demo-credentials"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

env_value() { [ -f "$ROOT/.env" ] && grep -E "^$1=" "$ROOT/.env" | tail -1 | cut -d= -f2- || true; }
PG_USER="${PG_USER:-$(env_value POSTGRES_USER)}"; PG_USER="${PG_USER:-optibuy}"
PG_DB="${PG_DB:-$(env_value POSTGRES_DB)}"; PG_DB="${PG_DB:-optibuy}"

CAFE_EMAIL="demo-cafe@$DOMAIN"; CAFE_NAME="Демо-кофейня"
SUPPLIER_EMAIL="demo-supplier@$DOMAIN"; SUPPLIER_NAME="Демо-поставщик Алма-Фуд"
OPERATOR_EMAIL="demo-operator-staff@$DOMAIN"
CAFE_ORG="Кофейня «Демо»"; SUPPLIER_ORG="Алма-Фуд (демо)"; BRANCH_NAME="Кафе на Абая (демо)"

die() { echo "ERROR: $*" >&2; exit 1; }
need() { command -v "$1" >/dev/null 2>&1 || die "'$1' is required"; }
need curl; need openssl
$COMPOSE version >/dev/null 2>&1 || die "'$COMPOSE' does not work"

psql_q() { $COMPOSE exec -T postgres psql -U "$PG_USER" -d "$PG_DB" -At -v ON_ERROR_STOP=1 -c "$1"; }

curl -fsS -o /dev/null "$BASE_URL/api/auth/csrf" || die "the stand does not answer at $BASE_URL (start it first: docker compose up -d)"

# ---- credentials file: lines "email=password"
touch "$CRED_FILE"; chmod 600 "$CRED_FILE" 2>/dev/null || true
stored_password() { grep -F "$1=" "$CRED_FILE" | tail -1 | cut -d= -f2- || true; }
remember() { echo "$1=$2" >> "$CRED_FILE"; }

# ---- tiny JSON helpers (no jq): first value of a string key / the whole body to a file
json_str() { sed -n "s/.*\"$1\" *: *\"\\([^\"]*\\)\".*/\\1/p" | head -1; }

# ---- HTTP with CSRF (double submit cookie) and a cookie jar per user
# call JAR METHOD PATH [BODY-FILE] -> body in $WORK/out, status in $STATUS
call() {
  local jar="$1" method="$2" path="$3" body="${4:-}" token
  curl -sS -o /dev/null -c "$jar" -b "$jar" "$BASE_URL/api/auth/csrf"
  token="$(grep XSRF-TOKEN "$jar" | tail -1 | awk '{print $NF}')"
  local args=(-sS -o "$WORK/out" -w '%{http_code}' -X "$method" -b "$jar" -c "$jar"
    -H "X-XSRF-TOKEN: $token" -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid 2>/dev/null || openssl rand -hex 16 | sed 's/\(........\)\(....\)\(....\)\(....\)\(............\)/\1-\2-\3-\4-\5/')")
  [ -n "$body" ] && args+=(-H 'Content-Type: application/json' --data-binary "@$body")
  STATUS="$(curl "${args[@]}" "$BASE_URL$path")"
}

login() { # JAR EMAIL PASSWORD -> 0 on success
  printf '{"email":"%s","password":"%s"}' "$2" "$3" > "$WORK/login.json"
  call "$1" POST /api/auth/login "$WORK/login.json"
  [ "$STATUS" = 200 ]
}

# ensure_user EMAIL DISPLAY_NAME JAR  -> signed in on JAR; remembers the password
ensure_user() {
  local email="$1" name="$2" jar="$3" pw
  pw="$(stored_password "$email")"
  if [ -n "$pw" ] && login "$jar" "$email" "$pw"; then
    echo "  $email: existing account, signed in"; return
  fi
  if [ -n "$pw" ]; then die "$email exists but the stored password no longer works; remove its line from $CRED_FILE and the account from the database, then run again"; fi
  # No stored password. If the account is already there we cannot know its password.
  if [ "$(psql_q "select count(*) from user_account where email = lower('$email')")" != 0 ]; then
    die "$email is already registered but $CRED_FILE has no password for it (delete the user or restore the file)"
  fi
  pw="$(openssl rand -base64 18 | tr -d '/+=' | cut -c1-16)Aa1"
  printf '{"email":"%s","password":"%s","displayName":"%s"}' "$email" "$pw" "$name" > "$WORK/reg.json"
  call "$jar" POST /api/auth/register "$WORK/reg.json"
  if grep -q REGISTRATION_CLOSED "$WORK/out"; then
    die "registration is closed (D-42): set REGISTRATION_OPEN=true in .env for this local stand, or use DEMO_ACCOUNTS_PASSWORD and ADMIN_EMAIL / ADMIN_PASSWORD"
  fi
  [ "$STATUS" = 201 ] || die "registration of $email failed: HTTP $STATUS $(cat "$WORK/out") (the limit is 10 per hour per address)"
  remember "$email" "$pw"
  login "$jar" "$email" "$pw" || die "sign-in after registration failed for $email"
  echo "  $email: registered"
}

# ensure_org JAR TYPE NAME -> sets ORG_ID
ensure_org() {
  local jar="$1" type="$2" name="$3" me
  call "$jar" GET /api/auth/me
  me="$(cat "$WORK/out")"
  if echo "$me" | grep -q "\"organizationType\" *: *\"$type\""; then
    ORG_ID="$(echo "$me" | sed -n 's/.*"organizationId" *: *"\([^"]*\)".*/\1/p' | head -1)"
    echo "  organization ($type): exists"; return
  fi
  printf '{"name":"%s","type":"%s"}' "$name" "$type" > "$WORK/org.json"
  call "$jar" POST /api/organizations "$WORK/org.json"
  [ "$STATUS" = 201 ] || die "creating the organization failed: HTTP $STATUS $(cat "$WORK/out")"
  ORG_ID="$(json_str id < "$WORK/out")"
  echo "  organization ($type): created"
}

echo "== Operator"
OP_JAR="$WORK/op.jar"
ensure_user "$OPERATOR_EMAIL" "Демо Оператор" "$OP_JAR"
psql_q "insert into staff_member (user_id, role, created_at) select id, 'OPERATOR', now() from user_account where email = lower('$OPERATOR_EMAIL') and not exists (select 1 from staff_member s where s.user_id = user_account.id)" >/dev/null
echo "  OPERATOR role granted (SQL)"

echo "== Café"
CAFE_JAR="$WORK/cafe.jar"
ensure_user "$CAFE_EMAIL" "$CAFE_NAME" "$CAFE_JAR"
ensure_org "$CAFE_JAR" CAFE "$CAFE_ORG"
CAFE_ORG_ID="$ORG_ID"
call "$CAFE_JAR" GET "/api/organizations/$CAFE_ORG_ID/branches"
if [ "$(cat "$WORK/out")" = "[]" ]; then
  call "$CAFE_JAR" GET /api/reference/delivery-zones
  # Алмалинский район: all five demo suppliers serve it, with different delivery terms (incl. «по договорённости» and unknown).
  ZONE_ID="$(tr '{' '\n' < "$WORK/out" | grep 'Алмалинский район' | json_str id)"
  [ -n "$ZONE_ID" ] || ZONE_ID="$(json_str id < "$WORK/out")"
  [ -n "$ZONE_ID" ] || die "no delivery zones: is the stand started with SPRING_PROFILES_ACTIVE=demo?"
  printf '{"name":"%s","address":{"city":"ALMATY","street":"проспект Абая","building":"10","unit":null,"comment":null,"location":null},"deliveryZoneId":"%s","contactName":"Айгерим","contactPhone":"+77000000001","isDefault":true}' "$BRANCH_NAME" "$ZONE_ID" > "$WORK/branch.json"
  call "$CAFE_JAR" POST "/api/organizations/$CAFE_ORG_ID/branches" "$WORK/branch.json"
  [ "$STATUS" = 201 ] || die "creating the branch failed: HTTP $STATUS $(cat "$WORK/out")"
  echo "  branch: created in a demo zone"
else
  echo "  branch: exists"
fi

echo "== Supplier"
SUP_JAR="$WORK/sup.jar"
ensure_user "$SUPPLIER_EMAIL" "$SUPPLIER_NAME" "$SUP_JAR"
ensure_org "$SUP_JAR" SUPPLIER "$SUPPLIER_ORG"
SUP_ORG_ID="$ORG_ID"
call "$SUP_JAR" GET "/api/organizations/$SUP_ORG_ID/supplier/profile"   # the first visit makes the profile
[ "$STATUS" = 200 ] || die "supplier profile: HTTP $STATUS $(cat "$WORK/out")"
CHANGED="$(psql_q "update supplier set verification_status = 'VERIFIED', published_at = coalesce(published_at, now()) where organization_id = '$SUP_ORG_ID' returning 1" | head -1)"
[ "$CHANGED" = 1 ] || die "the supplier row of organization $SUP_ORG_ID was not found"
echo "  profile: VERIFIED and published (SQL)"

echo
echo "================ DEMO ACCOUNTS ($BASE_URL) ================"
for pair in "Operator:$OPERATOR_EMAIL" "Cafe:$CAFE_EMAIL" "Supplier:$SUPPLIER_EMAIL"; do
  email="${pair#*:}"
  printf '%-9s %s   password: %s\n' "${pair%%:*}" "$email" "$(stored_password "$email")"
done
echo "Passwords are kept in $CRED_FILE (git-ignored)."
IMPORT_ID="$(psql_q "select id from supplier where is_demo and organization_id is null order by name limit 1" || true)"
if [ -n "$IMPORT_ID" ]; then
  echo
  echo "Operator import (/admin/imports): supplier profile id of an unmanaged DEMO supplier:"
  echo "  $IMPORT_ID   ($(psql_q "select name from supplier where id = '$IMPORT_ID'"))"
fi
