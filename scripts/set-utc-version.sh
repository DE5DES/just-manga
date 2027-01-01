#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
GRADLE_FILE="$SCRIPT_DIR/../app/build.gradle.kts"

VER_NAME="$(date -u '+%Y.%m.%d-%H%MZ')"
VER_CODE="$(python3 -c 'import time; print(int(time.time() // 60))')"

python3 - "$GRADLE_FILE" "$VER_NAME" "$VER_CODE" <<'PY'
import re, sys
from pathlib import Path

path = Path(sys.argv[1])
ver_name = sys.argv[2]
ver_code = sys.argv[3]
src = path.read_text(encoding="utf-8")
src, n1 = re.subn(r'val versionNameValue = "[^"]+"', f'val versionNameValue = "{ver_name}"', src, count=1)
src, n2 = re.subn(r'val versionCodeValue = \d+', f'val versionCodeValue = {ver_code}', src, count=1)
assert n1 == 1 and n2 == 1, f"Failed to update version fields (n1={n1}, n2={n2})"
path.write_text(src, encoding="utf-8")
PY

echo "Synced version -> $VER_NAME (versionCode=$VER_CODE)"
