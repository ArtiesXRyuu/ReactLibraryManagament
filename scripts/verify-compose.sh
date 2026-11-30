#!/usr/bin/env bash
set -euo pipefail
umask 077
cd "$(dirname "${BASH_SOURCE[0]}")/.."
: "${JAVA_HOME:?Set JAVA_HOME to your Java 21 installation}"
# Shell variables normally take precedence over --env-file in Compose.
unset LIBRARY_DB_ROOT_PASSWORD LIBRARY_DB_PASSWORD LIBRARY_HTTP_PORT LIBRARY_IMAGE_TAG
unset TEST_APP_ORIGIN TEST_OIDC_PORT TEST_FILES OKTA_OAUTH2_ISSUER OKTA_OAUTH2_AUDIENCE OKTA_OAUTH2_CLIENT_ID
unset LIBRARY_LOANS_ZONE LIBRARY_LOANS_STUDENT_CLAIM_VALUE LIBRARY_LOANS_ACADEMIC_CLAIM_VALUE
unset VITE_OIDC_ISSUER VITE_OIDC_AUDIENCE VITE_OIDC_CLIENT_ID VITE_API_BASE_URL LIBRARY_SECURITY_ALLOWED_ORIGINS
work=$(mktemp -d)
project="library-test-$(openssl rand -hex 6)"
proxy_pid=
compose=(docker compose --project-name "$project" --env-file "$work/compose.env"
    -f compose.yaml -f frontend_1/e2e/compose.yaml)
if [[ -n ${LIBRARY_TEST_COMPOSE_OVERRIDE:-} ]]; then
    compose+=(-f "$LIBRARY_TEST_COMPOSE_OVERRIDE")
fi

cleanup() {
    local status=$?
    trap - EXIT
    if [[ -n $proxy_pid ]]; then
        kill "$proxy_pid" 2>/dev/null || true
        wait "$proxy_pid" 2>/dev/null || true
    fi
    if [[ -s $work/compose.env ]]; then
        if (( status != 0 )); then
            "${compose[@]}" ps --all || true
            "${compose[@]}" logs --no-color --tail 65 backend frontend || true
        fi
        "${compose[@]}" down --volumes --remove-orphans --timeout 35 || status=1
        for kind in container volume network; do
            if [[ -n $(docker "$kind" ls -q --filter "label=com.docker.compose.project=$project") ]]; then
                printf 'Temporary Compose %s cleanup failed.\n' "$kind" >&2
                status=1
            fi
        done
    fi
    rm -r -- "$work"
    exit "$status"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

read -r app_port oidc_port http_port < <(python3 - <<'PY'
import socket
from contextlib import ExitStack
with ExitStack() as stack:
    sockets = [stack.enter_context(socket.socket()) for _ in range(3)]
    for listener in sockets:
        listener.bind(('127.0.0.1', 0))
    print(*(listener.getsockname()[1] for listener in sockets))
PY
)
app_origin="https://127.0.0.1:$app_port"
issuer="https://auth.library.test:$oidc_port"
cat > "$work/compose.env" <<ENV
LIBRARY_DB_ROOT_PASSWORD=$(openssl rand -hex 24)
LIBRARY_DB_PASSWORD=$(openssl rand -hex 24)
LIBRARY_HTTP_PORT=$http_port
LIBRARY_IMAGE_TAG=${LIBRARY_TEST_IMAGE_TAG:-e2e}
TEST_APP_ORIGIN=$app_origin
TEST_OIDC_PORT=$oidc_port
TEST_FILES=$work
OKTA_OAUTH2_ISSUER=$issuer/
OKTA_OAUTH2_AUDIENCE=urn:library:e2e-api
OKTA_OAUTH2_CLIENT_ID=library-e2e-spa
VITE_OIDC_ISSUER=$issuer
VITE_OIDC_AUDIENCE=urn:library:e2e-api
VITE_OIDC_CLIENT_ID=library-e2e-spa
ENV

openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj '/CN=Library disposable test CA' \
    -addext 'basicConstraints=critical,CA:TRUE' -keyout "$work/ca.key" -out "$work/ca.crt" > /dev/null 2>&1
openssl req -new -newkey rsa:2048 -nodes -subj '/CN=auth.library.test' \
    -keyout "$work/server.key" -out "$work/server.csr" > /dev/null 2>&1
printf 'subjectAltName=DNS:auth.library.test,IP:127.0.0.1\nextendedKeyUsage=serverAuth\n' > "$work/server.extensions"
openssl x509 -req -in "$work/server.csr" -CA "$work/ca.crt" -CAkey "$work/ca.key" -CAcreateserial \
    -days 1 -extfile "$work/server.extensions" -out "$work/server.crt" > /dev/null 2>&1
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$work/signing.key" > /dev/null 2>&1
"$JAVA_HOME/bin/keytool" -importcert -noprompt -alias library-test-ca -file "$work/ca.crt" \
    -keystore "$work/trust.p12" -storepass changeit > /dev/null
chmod 0644 "$work/trust.p12"
mkdir -p "$work/browser/.pki/nssdb"
certutil -N --empty-password -d "sql:$work/browser/.pki/nssdb"
certutil -A -n 'Disposable Library Test CA' -t 'C,,' -d "sql:$work/browser/.pki/nssdb" -i "$work/ca.crt"

"${compose[@]}" config --quiet
"${compose[@]}" build mysql backend frontend
"${compose[@]}" up -d --no-build --wait --wait-timeout 140
python3 frontend_1/e2e/tls-proxy.py "$app_port" "$http_port" "$work" &
proxy_pid=$!
for (( attempt=0; attempt<40; attempt++ )); do
    if curl --noproxy '*' --cacert "$work/ca.crt" -fsS "$app_origin/healthz" > /dev/null 2>&1; then
        break
    fi
    sleep 0.25
done
curl --noproxy '*' --cacert "$work/ca.crt" -fsS "$app_origin/healthz" > /dev/null
(
    cd frontend_1
    TEST_APP_ORIGIN="$app_origin" TEST_BROWSER_HOME="$work/browser" npm run test:e2e
)

mysql() {
    "${compose[@]}" exec -T mysql sh -c \
        'MYSQL_PWD="$MYSQL_PASSWORD" mysql -h127.0.0.1 -u"$MYSQL_USER" "$MYSQL_DATABASE" -Nse "$1"' mysql "$1"
}
migrations=$(mysql "SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1")
[[ $migrations == 1,2,3,4,5 ]]
snapshot=$(mysql "SELECT CONCAT((SELECT COUNT(*) FROM book),':',(SELECT COUNT(*) FROM history),':',(SELECT COUNT(*) FROM messages WHERE closed=1))")
[[ $snapshot == 6:1:1 ]]
printf 'Compose MySQL %s, Flyway %s, persisted book/history/reply counts %s.\n' "$(mysql 'SELECT VERSION()')" "$migrations" "$snapshot"

probe() {
    "${compose[@]}" exec -T backend sh -c 'wget -Y off -q -T 5 -O - "http://127.0.0.1:8080/actuator/health/$1"' probe "$1"
}
"${compose[@]}" stop mysql
probe liveness | grep -F '"status":"UP"'
if probe readiness >/dev/null; then
    printf 'Backend readiness remained up with MySQL stopped.\n' >&2
    exit 1
fi
"${compose[@]}" up -d --no-build --wait --wait-timeout 120 mysql
"${compose[@]}" restart backend frontend
"${compose[@]}" up -d --no-build --wait --wait-timeout 120
probe readiness | grep -F '"status":"UP"'
[[ $(mysql "SELECT CONCAT((SELECT COUNT(*) FROM book),':',(SELECT COUNT(*) FROM history),':',(SELECT COUNT(*) FROM messages WHERE closed=1))") == "$snapshot" ]]
curl --noproxy '*' --cacert "$work/ca.crt" -fsS "$app_origin/api/books" | python3 -c 'import json,sys; assert json.load(sys.stdin)["page"]["totalElements"] == 6'
"${compose[@]}" stop frontend backend mysql
"${compose[@]}" logs --no-color backend | grep -F 'Shutdown completed' > /dev/null
for name in backend frontend mysql; do
    docker image inspect "library-$name:${LIBRARY_TEST_IMAGE_TAG:-e2e}" \
        --format '{{index .RepoTags 0}} {{.Size}} bytes runtime user={{.Config.User}}'
done
printf 'Compose probes, persistence after restart, and graceful shutdown verified.\n'
