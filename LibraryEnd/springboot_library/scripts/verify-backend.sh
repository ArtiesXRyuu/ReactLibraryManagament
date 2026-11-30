#!/usr/bin/env bash
set -euo pipefail
umask 077
cd "$(dirname "${BASH_SOURCE[0]}")/.."

offline=()
case "${1:-}" in
    "") ;;
    --offline) offline=(-o); shift ;;
    *) printf 'Usage: bash scripts/verify-backend.sh [--offline]\n' >&2; exit 2 ;;
esac
if (( $# )); then
    printf 'Usage: bash scripts/verify-backend.sh [--offline]\n' >&2
    exit 2
fi
: "${JAVA_HOME:?Set JAVA_HOME to a JDK 21 installation.}"
java="$JAVA_HOME/bin/java"
keytool="$JAVA_HOME/bin/keytool"
maven=(bash ./mvnw)
if [[ -n ${BACKEND_MAVEN_EXECUTABLE:-} ]]; then
    maven=("$BACKEND_MAVEN_EXECUTABLE")
fi
maven_options=()
if [[ -n ${BACKEND_MAVEN_REPOSITORY:-} ]]; then
    maven_options+=("-Dmaven.repo.local=$BACKEND_MAVEN_REPOSITORY")
fi

work=$(mktemp -d)
container=
legacy_container=
oidc_pid=
app_pid=
cleanup() {
    local result=$?
    trap - EXIT
    for pid in "$app_pid" "$oidc_pid"; do
        if [[ -n $pid ]]; then
            kill "$pid" 2>/dev/null || true
            wait "$pid" 2>/dev/null || true
        fi
    done
    for database in "$container" "$legacy_container"; do
        if [[ -n $database ]]; then
            docker stop --time 10 "$database" >/dev/null 2>&1 || true
            if ! docker rm -fv "$database" >/dev/null; then
                printf 'Could not remove verification container %s.\n' "$database" >&2
                result=1
            fi
        fi
    done
    if ! rm -r -- "$work"; then
        result=1
    fi
    if (( result == 0 )); then
        printf 'Temporary verification resources removed.\n'
    fi
    exit "$result"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

printf 'MYSQL_ROOT_PASSWORD=%s\nMYSQL_PASSWORD=%s\nMYSQL_USER=library_test\nMYSQL_DATABASE=library_jpa_test\n' \
    "$(openssl rand -hex 24)" "$(openssl rand -hex 24)" > "$work/mysql.env"
docker build --tag library-mysql:verification ../../mysql
container=$(docker create --publish 127.0.0.1::3306 --env-file "$work/mysql.env" \
    library-mysql:verification --skip-log-bin)
docker start "$container" >/dev/null

mysql() {
    docker exec -i "$container" sh -c \
        'MYSQL_PWD="$MYSQL_PASSWORD" mysql --connect-timeout=2 -h 127.0.0.1 -u "$MYSQL_USER" --database="$MYSQL_DATABASE" "$@"' \
        mysql "$@"
}
deadline=$((SECONDS + 90))
until mysql -N -e 'SELECT 1' >/dev/null 2>&1; do
    if (( SECONDS >= deadline )); then
        printf 'Disposable MySQL did not become ready.\n' >&2
        exit 1
    fi
    sleep 1
done
if [[ -n $(mysql -N -e 'SHOW TABLES') ]]; then
    printf 'Fresh test schema must be empty.\n' >&2
    exit 1
fi

# Additional empty schemas are only accessible to the account in this disposable container.
{
printf "GRANT SELECT ON performance_schema.data_lock_waits TO 'library_test'@'%%';\n"
printf "GRANT SELECT ON performance_schema.events_errors_summary_global_by_error TO 'library_test'@'%%';\n"
printf "GRANT SELECT ON performance_schema.data_locks TO 'library_test'@'%%';\n"
for schema in library_fresh_test library_prior_test library_legacy_test library_compare_test library_drift_test \
    library_invalid_duplicate_test library_invalid_orphan_test library_invalid_inventory_test \
    library_invalid_date_test library_invalid_incomplete_test library_invalid_late_test \
    library_constraints_test library_indexes_test library_demo_test library_operator_source_test library_operator_test \
    library_transfer_test; do
    printf "CREATE DATABASE %s; GRANT ALL ON %s.* TO 'library_test'@'%%';\n" "$schema" "$schema"
done
} | docker exec -i "$container" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -u root'
printf 'MySQL %s, empty fixture schemas ready.\n' "$(mysql -N -e 'SELECT VERSION()')"


openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj /CN=127.0.0.1 \
    -addext subjectAltName=IP:127.0.0.1 -keyout "$work/issuer.key" -out "$work/issuer.crt" \
    > "$work/certificate.log" 2>&1
"$keytool" -importcert -noprompt -alias backend-test-issuer -file "$work/issuer.crt" \
    -keystore "$work/trust.p12" -storepass changeit >/dev/null
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$work/signing.key" \
    > "$work/signing-key.log" 2>&1
python3 scripts/oidc-test-fixture.py "$work/issuer.port" "$work/issuer.crt" "$work/issuer.key" "$work/signing.key" \
    > "$work/issuer.log" 2>&1 &
oidc_pid=$!
deadline=$((SECONDS + 15))
while [[ ! -s $work/issuer.port ]] || ! curl --noproxy '*' --cacert "$work/issuer.crt" --max-time 2 \
    -fsS "https://127.0.0.1:$(cat "$work/issuer.port")/.well-known/openid-configuration" >/dev/null 2>&1; do
    if ! kill -0 "$oidc_pid" 2>/dev/null || (( SECONDS >= deadline )); then
        printf 'Loopback HTTPS OIDC discovery did not become ready.\n' >&2
        exit 1
    fi
    sleep 1
done

source "$work/mysql.env"
port=$(docker port "$container" 3306/tcp | awk -F: '{print $NF}')
jdbc_url="jdbc:mysql://127.0.0.1:$port/library_jpa_test?sslMode=REQUIRED"
issuer="https://127.0.0.1:$(cat "$work/issuer.port")"
audience=urn:library:test-api
# Clear inherited application configuration and JVM options. Trust the test certificate in the test JVMs only.
isolated=(env -i "PATH=$PATH" "HOME=$HOME" "JAVA_HOME=$JAVA_HOME" MAVEN_SKIP_RC=1)
trust=("-Djavax.net.ssl.trustStore=$work/trust.p12" -Djavax.net.ssl.trustStorePassword=changeit)
"${isolated[@]}" "LIBRARY_JPA_TEST_URL=$jdbc_url" "LIBRARY_JPA_TEST_USERNAME=$MYSQL_USER" \
    "LIBRARY_JPA_TEST_PASSWORD=$MYSQL_PASSWORD" "LIBRARY_TEST_OIDC_ISSUER=$issuer" "OKTA_OAUTH2_ISSUER=$issuer" \
    "OKTA_OAUTH2_AUDIENCE=$audience" "LIBRARY_TEST_SIGNING_KEY=$work/signing.key" \
    LIBRARY_SECURITY_ALLOWED_ORIGINS=https://frontend.example.test \
    LIBRARY_LOANS_STUDENT_CLAIM_VALUE=student-test LIBRARY_LOANS_ACADEMIC_CLAIM_VALUE=academic-test \
    "${maven[@]}" "${offline[@]}" -B -ntp "${maven_options[@]}" "-Dlibrary.test.jvmArgs=\"${trust[0]}\" ${trust[1]}" clean verify

jar=target/library-backend.jar
python3 - "$jar" <<'PY'
import hashlib
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
from zipfile import ZipFile

expected = {"com.example.demo.DemoApplicationTests": 34,
            "com.example.demo.LoanConcurrencyTests": 28,
            "com.example.LibraryEnd.service.LoanPolicyTests": 14,
            "com.example.LibraryEnd.migration.MySqlMigrationTests": 13,
            "com.example.LibraryEnd.config.JwtConfigurationTests": 2,
            "com.example.LibraryEnd.config.RequiredDataSourceConfigurationTests": 6,
            "com.example.LibraryEnd.repository.MySqlPersistenceTests": 3}
for suite, minimum in expected.items():
    report = ET.parse(f"target/surefire-reports/TEST-{suite}.xml").getroot()
    if int(report.attrib["tests"]) < minimum or any(int(report.attrib[key]) for key in ("errors", "failures", "skipped")):
        sys.exit(f"Required suite did not pass in full: {suite}")

artifact = Path(sys.argv[1])
with ZipFile(artifact) as package:
    manifest = package.read("META-INF/MANIFEST.MF").decode()
    required = {
        "org/springframework/boot/loader/launch/JarLauncher.class",
        "BOOT-INF/classes/com/example/LibraryEnd/LibraryEndApplication.class",
        "BOOT-INF/classes/com/example/LibraryEnd/config/RequiredDataSourceConfiguration.class",
        "META-INF/spring.factories",
    }
    if (not required.issubset(package.namelist()) or not any(name.startswith("BOOT-INF/lib/") for name in package.namelist())
            or b"com.example.LibraryEnd.config.RequiredDataSourceConfiguration" not in package.read("META-INF/spring.factories")
            or "Start-Class: com.example.LibraryEnd.LibraryEndApplication" not in manifest
            or "Main-Class: org.springframework.boot.loader.launch.JarLauncher" not in manifest):
        sys.exit("Executable Spring Boot JAR verification failed")
with artifact.open("rb") as stream:
    digest = hashlib.file_digest(stream, "sha256").hexdigest()
print(f"Verified executable JAR: {artifact}, {artifact.stat().st_size} bytes, SHA-256 {digest}")
PY

awk '/^CREATE TABLE / { table = 1 } table { print } /^\) ENGINE=/ { table = 0 }' \
    ../../mysql/React-Springboot-Add-Tables-Script-1.sql | mysql --database=library_operator_source_test
mysql --database=library_operator_source_test -e "INSERT INTO book (id,title,copies,copies_available,img) VALUES (1,'Backup sample',1,1,0xFF0042)"
docker exec "$container" sh -c \
    'MYSQL_PWD="$MYSQL_PASSWORD" mysqldump -u "$MYSQL_USER" --single-transaction --no-tablespaces --hex-blob --set-gtid-purged=OFF library_operator_source_test' \
    > "$work/legacy-backup.sql"
test -s "$work/legacy-backup.sql"
mysql --database=library_operator_test < "$work/legacy-backup.sql"
[[ $(mysql --database=library_operator_test -N -e 'SELECT CONCAT(title,":",HEX(img)) FROM book WHERE id=1') == 'Backup sample:FF0042' ]]
printf 'Disposable legacy backup restored with matching sample bytes.\n'
operator=("${isolated[@]}" "SPRING_DATASOURCE_URL=${jdbc_url/library_jpa_test/library_operator_test}"
    "SPRING_DATASOURCE_USERNAME=$MYSQL_USER" "SPRING_DATASOURCE_PASSWORD=$MYSQL_PASSWORD"
    "$java" -Dloader.main=com.example.LibraryEnd.migration.LegacyBaseline -cp "$jar"
    org.springframework.boot.loader.launch.PropertiesLauncher)
"${operator[@]}" --check
[[ $(mysql --database=library_operator_test -N -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='flyway_schema_history'") == 0 ]]
"${operator[@]}" --approve-baseline-after-backup
[[ $(mysql --database=library_operator_test -N -e 'SELECT CONCAT(version,":",type) FROM flyway_schema_history') == 1:BASELINE ]]

"${isolated[@]}" "OKTA_OAUTH2_ISSUER=$issuer" python3 - "$java" "${trust[@]}" -jar "$jar" <<'PYTHON'
import subprocess
import sys

result = subprocess.run(sys.argv[1:], capture_output=True, text=True, timeout=25)
expected = ("Missing or unresolved database configuration: "
            "SPRING_DATASOURCE_URL, SPRING_DATASOURCE_USERNAME, SPRING_DATASOURCE_PASSWORD.")
log = result.stdout + result.stderr
if result.returncode != 1 or expected not in log or "HikariPool-1 - Starting" in log:
    sys.exit("Executable JAR did not reject missing datasource settings as expected")
print("Executable JAR rejected missing datasource settings before opening a pool (exit 1).")
PYTHON

start_jar() {
    local url=$1 log=$2 token_issuer=${3:-$issuer} deadline=$((SECONDS + 60))
    "${isolated[@]}" "SPRING_DATASOURCE_URL=$url" "SPRING_DATASOURCE_USERNAME=$MYSQL_USER" \
        "SPRING_DATASOURCE_PASSWORD=$MYSQL_PASSWORD" SPRING_JPA_HIBERNATE_DDLAUTO=validate \
        LIBRARY_LOANS_STUDENT_CLAIM_VALUE=student-test LIBRARY_LOANS_ACADEMIC_CLAIM_VALUE=academic-test \
        "OKTA_OAUTH2_ISSUER=$token_issuer" "OKTA_OAUTH2_AUDIENCE=$audience" SERVER_ADDRESS=127.0.0.1 SERVER_PORT=0 \
        "$java" "${trust[@]}" -jar "$jar" > "$log" 2>&1 &
    app_pid=$!
    until grep -q 'Started LibraryEndApplication' "$log"; do
        if ! kill -0 "$app_pid" 2>/dev/null || (( SECONDS >= deadline )); then
            printf 'Executable JAR startup failed or timed out.\n' >&2
            grep -E 'APPLICATION FAILED|Caused by:|Error starting ApplicationContext' "$log" \
                | sed -E 's/(jdbc:mysql:\/\/)[^[:space:]]+/\1[redacted]/g' >&2 || true
            exit 1
        fi
        sleep 1
    done
}

stop_jar() {
    local status=0
    kill "$app_pid"
    wait "$app_pid" || status=$?
    app_pid=
    [[ $status == 0 || $status == 143 ]]
}

start_jar "$jdbc_url" "$work/backend.log"
migration_history=$(mysql -N -e "SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1 AND version IS NOT NULL")
[[ $migration_history == 1,2,3,4,5 ]]
printf 'Flyway successful versions: %s\n' "$migration_history"
grep 'No migration necessary' "$work/backend.log"
grep 'Found 5 JPA repository interfaces' "$work/backend.log"
grep 'Initialized JPA EntityManagerFactory' "$work/backend.log"
grep 'HikariPool-1 - Added connection' "$work/backend.log"
http_port=$(sed -nE 's/^.*Tomcat started on port ([0-9]+).*$/\1/p' "$work/backend.log")
status=$(curl --noproxy '*' -sS --max-time 5 -o /dev/null -w '%{http_code}' "http://127.0.0.1:$http_port/api/books")
printf 'Executable JAR anonymous GET /api/books: HTTP %s\n' "$status"
[[ $status == 200 ]]
python3 - "$http_port" "$issuer" "$audience" "$work/signing.key" <<'PYTHON'
import base64
import datetime
import json
import subprocess
import sys
import time
import urllib.error
import urllib.request
import urllib.parse

port, issuer, audience, key = sys.argv[1:]

def encode(data):
    return base64.urlsafe_b64encode(data).rstrip(b"=")

def token(role, subject="jar-test-subject", category=None):
    header = {"alg": "RS256", "kid": "library-test", "typ": "JWT"}
    claims = {"iss": issuer, "aud": audience, "sub": subject, "exp": int(time.time()) + 180}
    if role:
        claims["userType"] = role
    if category:
        claims["borrowerCategory"] = category
    unsigned = b".".join(encode(json.dumps(part).encode()) for part in (header, claims))
    signature = subprocess.check_output(["openssl", "dgst", "-sha256", "-sign", key], input=unsigned)
    return (unsigned + b"." + encode(signature)).decode()

opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
def request(method, path, bearer, expected, payload=None):
    headers = {"Authorization": f"Bearer {bearer}"} if bearer else {}
    data = None
    if payload is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(payload).encode()
    req = urllib.request.Request(f"http://127.0.0.1:{port}{path}", data=data, headers=headers, method=method)
    try:
        with opener.open(req, timeout=5) as response:
            actual = response.status
            content = response.read()
    except urllib.error.HTTPError as error:
        actual = error.code
        content = error.read()
    print(f"Executable JAR {method} {path}: HTTP {actual} (expected {expected})")
    if actual != expected:
        sys.exit(1)
    return json.loads(content) if actual == 200 and content else None

user_token, admin_token = token(None), token("admin")
for path, bearer, expected in (
    ("/api/histories/secure/mine", None, 401),
    ("/api/histories/secure/mine", user_token, 200),
    ("/api/messages/secure/admin/queue", user_token, 403),
    ("/api/messages/secure/admin/queue", admin_token, 200),
):
    request("GET", path, bearer, expected)

title = "JAR transactional smoke"
request("POST", "/api/admin/secure/add/book", admin_token, 200, {"title": title, "copies": 1, "author": "Test author", "category": "FE",
                                                         "description": "Isolated verification sample."})
search = "/api/books/search/findByTitleContaining?" + urllib.parse.urlencode({"title": title})
book, = request("GET", search, None, 200)["_embedded"]["books"]
book_id = book["id"]
for operation, expected in (("checkout", 200), ("checkout", 409), ("renew/loan", 200),
                            ("return", 200), ("return", 404)):
    request("PUT", f"/api/books/secure/{operation}?bookId={book_id}", user_token, expected)
if request("GET", f"/api/books/{book_id}", None, 200)["copiesAvailable"] != 1:
    sys.exit("JAR loan lifecycle did not restore inventory")
histories = request("GET", "/api/histories/secure/mine", user_token, 200)["_embedded"]["histories"]
if sum(history["title"] == title for history in histories) != 1:
    sys.exit("JAR loan lifecycle did not preserve one history snapshot")

for claim, category, days in ((None, "STANDARD", 7), ("student-test", "STUDENT", 27),
                              ("academic-test", "ACADEMIC", 37)):
    borrower = token(None, "jar-policy-" + category, claim)
    policy_path = "/api/books/secure/loan-policy"
    view = request("GET", policy_path, borrower, 200)
    if (view["category"], view["loanDays"], view["remainingCapacity"]) != (category, days, 5):
        sys.exit("JAR reported an unexpected borrower policy")
    request("PUT", f"/api/books/secure/checkout?bookId={book_id}", borrower, 200)
    stored = request("GET", "/api/books/secure/currentloans", borrower, 200)[0]["dueDate"]
    today = datetime.datetime.now(datetime.timezone.utc).date()
    due = today + datetime.timedelta(days=days)
    if due.weekday() >= 5:
        due += datetime.timedelta(days=7 - due.weekday())
    if stored != due.isoformat():
        sys.exit("JAR persisted an unexpected due date")
    request("PUT", f"/api/books/secure/return?bookId={book_id}", borrower, 200)
    print(f"Executable JAR policy {category}: {days} days, due date and return verified")


review_path = "/api/reviews/secure"
request("POST", review_path, user_token, 200, {"bookId": book_id, "rating": 4.5, "reviewDescription": "Private fixture notes"})
request("POST", review_path, user_token, 409, {"bookId": book_id, "rating": 3})
summary = request("GET", f"/api/reviews/summary?bookId={book_id}", None, 200)
if summary != {"count": 1, "average": 4.5}:
    sys.exit("JAR returned an unexpected rating summary")
ratings = request("GET", f"/api/reviews/search/findByBookId?bookId={book_id}", None, 200)["_embedded"]["reviews"]
if any(set(review) - {"id", "bookId", "date", "rating"} for review in ratings):
    sys.exit("JAR published private review fields")

message_title = "Isolated JAR message"
request("POST", "/api/messages/secure/add/message", user_token, 200, {"title": message_title, "question": "Verification question?"})
queue = request("GET", "/api/messages/secure/admin/queue", admin_token, 200)["_embedded"]["messages"]
message, = (entry for entry in queue if entry["title"] == message_title)
reply = {"id": message["id"], "response": "Verification reply."}
request("PUT", "/api/messages/secure/admin/message", user_token, 403, reply)
request("PUT", "/api/messages/secure/admin/message", admin_token, 200, reply)
request("PUT", "/api/messages/secure/admin/message", admin_token, 409, reply)
mine = request("GET", "/api/messages/secure/mine", user_token, 200)["_embedded"]["messages"]
if not any(entry["id"] == message["id"] and entry["closed"] and entry["response"] == reply["response"] for entry in mine):
    sys.exit("JAR did not persist the single administrative reply")


PYTHON
stop_jar
grep 'HikariPool-1 - Shutdown completed' "$work/backend.log"

# Use an unused loopback HTTPS endpoint to check the anonymous startup contract.
start_jar "$jdbc_url" "$work/anonymous.log" 'https://127.0.0.1:1'
anonymous_port=$(sed -nE 's/^.*Tomcat started on port ([0-9]+).*$/\1/p' "$work/anonymous.log")
[[ $(curl --noproxy '*' -sS --max-time 5 -o /dev/null -w '%{http_code}' "http://127.0.0.1:$anonymous_port/api/books") == 200 ]]
unverified_token=$(openssl rand -hex 24)
[[ $(curl --noproxy '*' -sS --max-time 10 -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $unverified_token" \
    "http://127.0.0.1:$anonymous_port/api/histories/secure/mine") == 401 ]]
stop_jar
printf 'Unavailable issuer smoke passed: public catalog 200, unverified bearer rejected with 401.\n'

# Rehearse a logical V5 transfer with a separate 8.0 engine and volumes.
legacy_container=$(docker create --publish 127.0.0.1::3306 --env-file "$work/mysql.env" \
    mysql:8.0.46@sha256:7dcddc01f13bab2f15cde676d44d01f61fc9f99fe7785e86196dfc07d358ae2b --skip-log-bin)
docker start "$legacy_container" >/dev/null
legacy_port=$(docker port "$legacy_container" 3306/tcp | awk -F: '{print $NF}')
legacy_mysql() {
    docker exec -i "$legacy_container" sh -c \
        'MYSQL_PWD="$MYSQL_PASSWORD" mysql --connect-timeout=2 -h127.0.0.1 -u"$MYSQL_USER" --default-character-set=utf8mb4 "$MYSQL_DATABASE" "$@"' mysql "$@"
}
deadline=$((SECONDS + 90))
until legacy_mysql -N -e 'SELECT 1' >/dev/null 2>&1; do
    if (( SECONDS >= deadline )); then
        printf 'Disposable MySQL 8.0 transfer source did not become ready.\n' >&2
        exit 1
    fi
    sleep 1
done
start_jar "jdbc:mysql://127.0.0.1:$legacy_port/library_jpa_test?sslMode=REQUIRED" "$work/transfer-source.log"
stop_jar
legacy_mysql < scripts/v5-transfer-fixture.sql
[[ $(legacy_mysql -N -e "SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1") == 1,2,3,4,5 ]]

dump() {
    local engine=$1 schema=$2
    shift 2
    docker exec "$engine" sh -c \
        'MYSQL_PWD="$MYSQL_PASSWORD" mysqldump -h127.0.0.1 -u"$MYSQL_USER" --single-transaction --set-gtid-purged=OFF --no-tablespaces --hex-blob --skip-extended-insert --skip-add-drop-table "$@"' \
        mysqldump "$@" "$schema"
}
dump "$legacy_container" library_jpa_test > "$work/v5-transfer.sql"
mysql --default-character-set=utf8mb4 --database=library_transfer_test < "$work/v5-transfer.sql"
dump "$container" library_transfer_test --no-create-info > "$work/restored-rows.sql"
sed -n '/^INSERT INTO /p' "$work/v5-transfer.sql" > "$work/source-rows"
sed -n '/^INSERT INTO /p' "$work/restored-rows.sql" > "$work/target-rows"
[[ $(wc -l < "$work/source-rows") == 13 ]]
cmp "$work/source-rows" "$work/target-rows"
[[ $(mysql --database=library_transfer_test -N -e "SELECT COUNT(DISTINCT user_email) FROM checkout") == 2 ]]
[[ $(mysql --database=library_transfer_test -N -e "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND collation_name='utf8mb4_0900_bin'") == 6 ]]
start_jar "${jdbc_url/library_jpa_test/library_transfer_test}" "$work/transfer-target.log"
grep 'No migration necessary' "$work/transfer-target.log"
grep 'Initialized JPA EntityManagerFactory' "$work/transfer-target.log"
stop_jar
printf 'Verified logical MySQL 8.0-to-8.4 V5 transfer with matching rows, exact collation and Hibernate validation.\n'
