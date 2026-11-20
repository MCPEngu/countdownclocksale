#!/usr/bin/env bash
# ==============================================================================
# Provisions the "Android-Zero-Vuln-80-Coverage" Quality Gate in SonarQube via REST API
# Enforces:
#   - Overall & New Code Coverage >= 80%
#   - 0 Vulnerabilities (Overall & New)
#   - Security & Reliability Ratings = A (1)
#   - 100% Security Hotspots Reviewed
# ==============================================================================
set -euo pipefail

SONAR_URL="${SONAR_HOST_URL:-http://127.0.0.1:9000}"
SONAR_AUTH_TOKEN="${SONAR_TOKEN:?Set SONAR_TOKEN to an admin user token from SonarQube}"
GATE_NAME="Android-Zero-Vuln-80-Coverage"
PROJECT_KEY="com.mcpengu1.countdownclocksale"

api() {
    curl -fsS -u "${SONAR_AUTH_TOKEN}:" "$@"
}

echo "[1/4] Creating Quality Gate '${GATE_NAME}' on ${SONAR_URL}..."
api -X POST "${SONAR_URL}/api/qualitygates/create" --data-urlencode "name=${GATE_NAME}" >/dev/null || true

add_condition() {
    local metric="$1" op="$2" error="$3"
    api -X POST "${SONAR_URL}/api/qualitygates/create_condition" \
        --data-urlencode "gateName=${GATE_NAME}" \
        --data-urlencode "metric=${metric}" \
        --data-urlencode "op=${op}" \
        --data-urlencode "error=${error}" >/dev/null
}

echo "[2/4] Configuring >80% coverage & zero-vulnerability conditions..."
add_condition "coverage" "LT" "80"
add_condition "new_coverage" "LT" "80"
add_condition "vulnerabilities" "GT" "0"
add_condition "new_vulnerabilities" "GT" "0"
add_condition "security_rating" "GT" "1"
add_condition "reliability_rating" "GT" "1"
add_condition "security_hotspots_reviewed" "LT" "100"

echo "[3/4] Setting '${GATE_NAME}' as default Quality Gate..."
api -X POST "${SONAR_URL}/api/qualitygates/set_as_default" \
    --data-urlencode "name=${GATE_NAME}" >/dev/null

echo "[4/4] Binding project '${PROJECT_KEY}' (if already created)..."
api -X POST "${SONAR_URL}/api/qualitygates/select" \
    --data-urlencode "gateName=${GATE_NAME}" \
    --data-urlencode "projectKey=${PROJECT_KEY}" >/dev/null || true

echo "Done! Quality Gate '${GATE_NAME}' is active (>=80% coverage, 0 critical vulnerabilities)."
