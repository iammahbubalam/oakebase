#!/usr/bin/env bash
# After a deploy or an update: prove the site answers over HTTPS with the security headers the app promises.
#
#   deploy/smoke.sh https://erp.example.com        (or http://localhost:3000 for a local check; HTTPS-only checks are then skipped)
set -uo pipefail
base="${1:?usage: deploy/smoke.sh https://your.address}"
failed=0
ok()   { printf '  ok    %s\n' "$1"; }
bad()  { printf '  FAIL  %s\n' "$1"; failed=1; }
check() { if eval "$2"; then ok "$1"; else bad "$1"; fi; }

headers="$(curl -sSI --max-time 20 "$base/login")" || { echo "cannot reach $base"; exit 1; }
status="$(printf '%s' "$headers" | head -1 | awk '{print $2}')"
check "the sign-in page answers 200" '[ "$status" = 200 ]'
check "Content-Security-Policy is set" 'printf "%s" "$headers" | grep -qi "^content-security-policy:"'
check "location is allowed for this site only" 'printf "%s" "$headers" | grep -qi "^permissions-policy:.*geolocation=(self)"'
check "framing is refused" 'printf "%s" "$headers" | grep -qi "^x-frame-options: DENY"'
check "the server does not announce itself (no X-Powered-By)" '! printf "%s" "$headers" | grep -qi "^x-powered-by:"'

case "$base" in
  https://*)
    check "HTTPS carries Strict-Transport-Security" 'printf "%s" "$headers" | grep -qi "^strict-transport-security:"'
    plain="http://${base#https://}"
    code="$(curl -s -o /dev/null -w '%{http_code}' --max-time 20 "$plain/login")"
    check "plain http redirects to https" '[ "$code" = 301 ] || [ "$code" = 308 ] || [ "$code" = 302 ] || [ "$code" = 307 ]'
    ;;
  *) echo "  skip  HTTPS checks (not an https address)";;
esac

# The backend's API documentation is a development tool: it must not be reachable through the public site.
docs="$(curl -s -o /dev/null -w '%{http_code}' --max-time 20 "$base/v3/api-docs")"
check "API documentation is not served (got $docs)" '[ "$docs" != 200 ]'

[ "$failed" = 0 ] && echo "smoke check passed" || { echo "SMOKE CHECK FAILED"; exit 1; }
