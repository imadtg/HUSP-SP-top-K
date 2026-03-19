#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"

tmp_sources="$(mktemp)"
trap 'rm -f "$tmp_sources"' EXIT

find . -maxdepth 1 -name '*.java' | sort > "$tmp_sources"
find HUSP_SP -maxdepth 1 -name '*.java' | sort >> "$tmp_sources"

javac -d . @"$tmp_sources"

echo "Built HUSP-SP classes in $repo_root"
