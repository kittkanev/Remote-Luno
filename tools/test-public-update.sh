#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JSON_JAR:?Set JSON_JAR to an org.json JVM JAR (e.g. org.json:json:20240303)}"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
sources=(src/com/remoteluno/app/{UpdatePolicy,PublicUpdate}.java tests/PublicUpdateTest.java)
if command -v javac >/dev/null; then
  javac --release 8 -encoding UTF-8 -cp "$JSON_JAR" -d "$work" "${sources[@]}"
else
  java -jar "${ECJ_JAR:?Install javac or set ECJ_JAR}" -8 -proc:none -encoding UTF-8 -cp "$JSON_JAR" -d "$work" "${sources[@]}"
fi
java -cp "$work:$JSON_JAR" com.remoteluno.app.PublicUpdateTest "$@"
