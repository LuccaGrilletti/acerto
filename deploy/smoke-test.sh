#!/usr/bin/env bash
# Smoke test of the production setup, run by CI and runnable by hand from any folder: it builds the
# image through compose.yaml, starts the whole stack on localhost, checks from outside what the
# tests inside the JVM cannot see, and removes everything again, volumes included.
#
# It never reads deploy/.env: the settings below are throwaway ones. Needs Docker with compose,
# curl, Python 3 and ports 80 and 443 free on 127.0.0.1.
set -euo pipefail

cd "$(dirname "$0")"

project=acerto-smoke
image="$project-app"
export ACERTO_DOMAIN=localhost
ACERTO_DB_PASSWORD="smoke-$RANDOM$RANDOM$RANDOM"
export ACERTO_DB_PASSWORD
export ACERTO_ADMIN_EMAIL='' ACERTO_ADMIN_PASSWORD=''

python=''
for candidate in python3 python; do
    # On Windows python3 may be a stub that only offers to install Python.
    if "$candidate" -c '' >/dev/null 2>&1; then python="$candidate"; break; fi
done
[ -n "$python" ] || { echo "Python 3 is required" >&2; exit 1; }
jar="$(mktemp)"

compose() {
    # An empty env file, so a real deploy/.env on this machine is never read.
    docker compose --project-name "$project" --env-file "$empty_env" \
        --file compose.yaml --file smoke-test.override.yaml "$@"
}
empty_env="$(mktemp)"

# Maven downloads for the image build: CI gives its own, anywhere else an empty folder will do.
no_maven_cache="$(mktemp -d)"
export ACERTO_MAVEN_CACHE="${ACERTO_MAVEN_CACHE:-$no_maven_cache}"

# Who listens on the web ports. Linux only; sudo, where it needs no password, names the processes.
web_ports() {
    echo "--- who uses ports 80 and 443"
    { sudo -n ss -anptu '( sport = :80 or sport = :443 )' \
        || ss -anptu '( sport = :80 or sport = :443 )'; } 2>/dev/null || true
}

cleanup() {
    status=$?
    if [ "$status" -ne 0 ]; then
        echo "--- application log" >&2
        compose logs --no-color app >&2 || true
        echo "--- Caddy log" >&2
        compose logs --no-color caddy >&2 || true
        web_ports >&2
    fi
    compose down --volumes --remove-orphans >/dev/null 2>&1 || true
    rm -f "$jar" "$empty_env"
    rmdir "$no_maven_cache"
    exit "$status"
}
trap cleanup EXIT

fail() { echo "FAIL: $*" >&2; exit 1; }
ok() { echo "ok: $*"; }

# Every non-blank line on standard input must be one JSON object.
all_json() {
    "$python" -c '
import json, sys
lines = [line for line in sys.stdin if line.strip()]
assert lines, "no output"
for line in lines:
    if not isinstance(json.loads(line), dict):
        raise SystemExit("not a JSON object: " + line)
'
}

compose build --quiet app

# 1. Without the database settings the application refuses to start, and says why, in JSON.
if output="$(docker run --rm "$image" 2>&1)"; then
    fail "the application started without the database settings"
fi
grep -q 'Missing production settings: ACERTO_DB_URL, ACERTO_DB_USERNAME, ACERTO_DB_PASSWORD' <<<"$output" \
    || fail "the refusal does not name the missing settings: $output"
all_json <<<"$output" || fail "the refusal is not logged as JSON"
ok "refuses to start without the database settings, logging JSON"

# 2. The whole stack starts: database and application by their own health checks. Caddy has none, so
# for it Compose waits only for the container to run, which is before it accepts connections and has
# its certificate: ask until it answers over HTTPS. Any status will do; the checks below judge it.
web_ports
compose up --detach --wait --wait-timeout 240 >/dev/null || fail "the stack did not become healthy"
deadline=$((SECONDS + 60))
until curl --silent --insecure --max-time 5 --output /dev/null https://localhost/login; do
    [ "$SECONDS" -lt "$deadline" ] || fail "Caddy did not answer over HTTPS within 60 seconds"
    sleep 1
done
ok "database and application are healthy and Caddy answers"

# 3. From outside, through Caddy.
redirect="$(curl --silent --output /dev/null --write-out '%{http_code} %{redirect_url}' http://localhost/login)"
[ "$redirect" = "308 https://localhost/login" ] || fail "plain HTTP answered '$redirect'"
ok "plain HTTP redirects to HTTPS"

# Caddy's own certificate authority signs localhost; this test does not install it.
login="$(curl --silent --insecure --cookie-jar "$jar" --dump-header - https://localhost/login)"
grep -qiE '^HTTP/[0-9.]+ 200' <<<"$login" || fail "the login page did not answer 200"
grep -qi '^strict-transport-security:' <<<"$login" || fail "no HSTS header"
grep -qi '^content-security-policy:' <<<"$login" || fail "no Content-Security-Policy header"
grep -qiE '^set-cookie:.*; *secure' <<<"$login" || fail "the session cookie is not Secure"
ok "the login page is served over HTTPS with HSTS, CSP and a Secure cookie"

health="$(curl --silent --insecure --output /dev/null --write-out '%{http_code}' https://localhost/actuator/health)"
[ "$health" = 404 ] || fail "/actuator/health answered $health from outside"
ok "the health endpoint is not served outside"

# 4. A failed login is logged with the visitor's address, not Caddy's (forwarded headers, ADR-0015).
csrf="$(sed -n 's/.*name="_csrf" value="\([^"]*\)".*/\1/p' <<<"$login" | head -n 1)"
[ -n "$csrf" ] || fail "no CSRF token on the login page"
failed="$(curl --silent --insecure --cookie "$jar" --output /dev/null --write-out '%{http_code} %{redirect_url}' \
    --data-urlencode "_csrf=$csrf" --data-urlencode 'email=nobody@example.com' \
    --data-urlencode 'password=not the password' https://localhost/login)"
[ "$failed" = "302 https://localhost/login?error" ] || fail "a failed login answered '$failed'"

caddy_address="$(docker inspect --format '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' \
    "$(compose ps --quiet caddy)")"
logged="$(compose logs --no-color --no-log-prefix app | grep 'Login failed (BadCredentialsException) from ' | tail -n 1)"
[ -n "$logged" ] || fail "the failed login was not logged"
grep -q "from $caddy_address\"" <<<"$logged" && fail "the log has Caddy's address, not the visitor's: $logged"
ok "a failed login is logged with the visitor's address"

# 5. Everything the application wrote while running is JSON.
compose logs --no-color --no-log-prefix app | all_json || fail "the application log has lines that are not JSON"
ok "the application log is JSON only"
