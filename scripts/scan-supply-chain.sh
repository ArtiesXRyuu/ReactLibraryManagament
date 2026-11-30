#!/usr/bin/env bash
set -euo pipefail
umask 077
cd "$(dirname "${BASH_SOURCE[0]}")/.."
report="$PWD/security-scan-output"
mkdir -p "$report"
work=$(mktemp -d)
trap 'rm -r -- "$work"' EXIT
cache=${LIBRARY_TRIVY_CACHE:-"$work/cache"}
mkdir -p "$cache"
cache=$(cd "$cache" && pwd)
scanner=aquasec/trivy@sha256:8f6bb947dbc528902e11f2f5be52f7b519f6a39d5d148f41166f2040499768fb
mysql=mysql:8.0.46@sha256:7dcddc01f13bab2f15cde676d44d01f61fc9f99fe7785e86196dfc07d358ae2b
trust=()
if [[ -n ${LIBRARY_TRIVY_CA_BUNDLE:-} ]]; then
    trust=(-v "$LIBRARY_TRIVY_CA_BUNDLE:/scan-ca.pem:ro" -e SSL_CERT_FILE=/scan-ca.pem)
fi

trivy() {
    docker run --rm "${trust[@]}" -v "$cache:/cache" -v "$work:/input:ro" \
        -v "$report:/report" "$scanner" --cache-dir /cache "$@"
}

report_gate() {
    python3 - "$1" <<'PY'
import json
import sys
from pathlib import Path

report = json.loads(Path(sys.argv[1]).read_text())
vulnerabilities = [item for result in report.get("Results", []) for item in result.get("Vulnerabilities", [])]
fixed = [item for item in vulnerabilities if item["Severity"] in {"HIGH", "CRITICAL"} and item.get("FixedVersion")]
print(f"{Path(sys.argv[1]).name}: {len(vulnerabilities)} advisories, {len(fixed)} high/critical with a fix")
for item in fixed:
    print(item["VulnerabilityID"], item["PkgName"], item["InstalledVersion"], item["FixedVersion"])
raise SystemExit(bool(fixed))
PY
}

case "${1:-}" in
    dependencies)
        status=0
        if [[ -f LibraryEnd/springboot_library/target/classes/META-INF/sbom/application.cdx.json ]]; then
            cp LibraryEnd/springboot_library/target/classes/META-INF/sbom/application.cdx.json "$report/backend.cdx.json"
            trivy sbom --db-repository ghcr.io/aquasecurity/trivy-db:2 \
                --format json --output /report/maven-vulnerabilities.json /report/backend.cdx.json
            report_gate "$report/maven-vulnerabilities.json" || status=1
        else
            printf 'Backend CycloneDX report missing. Run Maven verify first.\n' >&2
            status=1
        fi
        exit "$status"
        ;;
    images)
        : "${2:?Provide the local image tag}"
        trivy --version > "$report/trivy-version.txt"
        status=0
        for service in backend frontend mysql; do
            image="library-$service:$2"
            if [[ $service == mysql ]]; then
                image=$mysql
            fi
            docker save -o "$work/image.tar" "$image"
            trivy image --java-db-repository ghcr.io/aquasecurity/trivy-java-db:1 --format cyclonedx \
                --input /input/image.tar --output "/report/$service-image.cdx.json"
            trivy image --db-repository ghcr.io/aquasecurity/trivy-db:2 \
                --java-db-repository ghcr.io/aquasecurity/trivy-java-db:1 --scanners vuln,license --format json \
                --input /input/image.tar --output "/report/$service-image-audit.json"
            # Preserve all findings in the report and gate on high or critical findings with available fixes.
            report_gate "$report/$service-image-audit.json" || status=1
            rm "$work/image.tar"
        done
        exit "$status"
        ;;
    *)
        printf 'Usage: %s dependencies | images IMAGE_TAG\n' "$0" >&2
        exit 2
        ;;
esac
