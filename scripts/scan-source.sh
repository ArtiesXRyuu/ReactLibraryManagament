#!/usr/bin/env bash
set -euo pipefail
umask 077
cd "$(dirname "${BASH_SOURCE[0]}")/.."
report="$PWD/security-scan-output"
mkdir -p "$report"
snapshot=$(mktemp -d)
trap 'rm -r -- "$snapshot"' EXIT
git archive HEAD | tar -x -C "$snapshot"
image=zricethezav/gitleaks:v8.30.0@sha256:691af3c7c5a48b16f187ce3446d5f194838f91238f27270ed36eef6359a574d9
scan=(docker run --rm --network none --read-only -v "$report:/report")
"${scan[@]}" -v "$snapshot:/source:ro" "$image" dir /source --config /source/.gitleaks.toml --redact=100 --no-banner \
    --report-format=json --report-path=/report/gitleaks-current.json
history_result=0
"${scan[@]}" -e GIT_CONFIG_COUNT=1 -e GIT_CONFIG_KEY_0=safe.directory -e GIT_CONFIG_VALUE_0=/source \
    -v "$PWD:/source:ro" "$image" git /source --config /source/.gitleaks.toml \
    --log-opts=--all --redact=100 --no-banner --exit-code=17 \
    --report-format=json --report-path=/report/gitleaks-history.json || history_result=$?
if [[ $history_result == 17 ]]; then
    printf 'The full-history scan returned findings. Review the redacted report. The current source gate passed.\n'
    exit 17
fi
exit "$history_result"
