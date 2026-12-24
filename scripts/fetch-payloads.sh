#!/usr/bin/env bash
set -euo pipefail

DEST_ROOT="${1:-apk/app/src/main/assets/payload}"
MESA_URL="https://github.com/ilfaraketik1/inoi-mesa/releases/download/inoi-a75-latest"
R54_URL="https://github.com/ilfaraketik1/inoi-r54/releases/download/r54p1-inoi-latest"

TMPDIR="$(mktemp -d)"
trap 'rm -rf "$TMPDIR"' EXIT

echo ">>> Fetching Mesa payload from ${MESA_URL}"
mkdir -p "${DEST_ROOT}/mesa/vendor"
curl -fsSL -o "${TMPDIR}/mesa-overlay.zip" "${MESA_URL}/mesa-inoi-a75-overlay.zip"
curl -fsSL -o "${DEST_ROOT}/mesa/payload-metadata.json" "${MESA_URL}/payload-metadata.json"
unzip -q -o "${TMPDIR}/mesa-overlay.zip" -d "${TMPDIR}/mesa"
if [ -d "${TMPDIR}/mesa/system/vendor" ]; then
  cp -a "${TMPDIR}/mesa/system/vendor/." "${DEST_ROOT}/mesa/vendor/"
fi
if [ -f "${TMPDIR}/mesa/system.prop" ]; then
  cp -f "${TMPDIR}/mesa/system.prop" "${DEST_ROOT}/mesa/system.prop"
fi

echo ">>> Fetching R54 payload from ${R54_URL}"
mkdir -p "${DEST_ROOT}/r54/vendor"
curl -fsSL -o "${TMPDIR}/r54-packaged.zip" "${R54_URL}/inoi-a75-payload-r54p1-packaged.zip"
curl -fsSL -o "${DEST_ROOT}/r54/egl-yuv-buckets.prop" "${R54_URL}/egl-yuv-buckets.prop"
curl -fsSL -o "${DEST_ROOT}/r54/file_contexts.add" "${R54_URL}/file_contexts.add"
curl -fsSL -o "${DEST_ROOT}/r54/payload-metadata.json" "${R54_URL}/payload-metadata.json"
unzip -q -o "${TMPDIR}/r54-packaged.zip" -d "${TMPDIR}/r54"
if [ -d "${TMPDIR}/r54/vendor" ]; then
  cp -a "${TMPDIR}/r54/vendor/." "${DEST_ROOT}/r54/vendor/"
fi

# Generate compact file manifests so the Android app can enumerate overlay files cleanly
DEST_ABS="$(cd "${DEST_ROOT}" && pwd)"
(cd "${DEST_ABS}/mesa/vendor" && find . -type f | sed 's|^\./||' | sort > "${DEST_ABS}/mesa/files.txt")
(cd "${DEST_ABS}/r54/vendor" && find . -type f | sed 's|^\./||' | sort > "${DEST_ABS}/r54/files.txt")

echo ">>> Mesa files: $(wc -l < "${DEST_ABS}/mesa/files.txt")"
echo ">>> R54 files:  $(wc -l < "${DEST_ABS}/r54/files.txt")"
