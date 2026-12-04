#!/usr/bin/env bash
set -euo pipefail
out="${1:?Usage: tools/prepare-ac.sh OUTPUT_DIRECTORY}"
base="$(cd "$(dirname "$0")" && pwd)"
if [[ -n "${LUNO_SMARTIR_CHECKOUT:-}" ]]; then
  python3 "$base/ac_catalog.py" "$LUNO_SMARTIR_CHECKOUT" --out "$out"
else
  scratch="$(mktemp -d)"
  trap 'rm -rf "$scratch"' EXIT
  revision="$(sed -n 's/^SMARTIR_REV = "\([0-9a-f]*\)"$/\1/p' "$base/ac_catalog.py")"
  [[ "$revision" =~ ^[0-9a-f]{40}$ ]]
  git -C "$scratch" init -q
  git -C "$scratch" fetch --quiet --depth=1 https://github.com/smartHomeHub/SmartIR.git "$revision"
  git -C "$scratch" checkout --quiet --detach FETCH_HEAD
  python3 "$base/ac_catalog.py" "$scratch" --out "$out"
fi
