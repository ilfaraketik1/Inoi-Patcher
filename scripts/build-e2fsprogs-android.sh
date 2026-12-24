#!/usr/bin/env bash
set -euo pipefail

# Builds statically linked aarch64 e2fsck, resize2fs, and tune2fs from official
# e2fsprogs v1.47.2 source so the Android APK can run:
#   e2fsck -fy -> tune2fs -m 0 -> resize2fs -M

E2FSPROGS_VER="1.47.2"
DEST_DIR="${1:-bin/Android/aarch64}"
mkdir -p "${DEST_DIR}"
DEST_ABS="$(cd "${DEST_DIR}" && pwd)"

if [ -x "${DEST_ABS}/e2fsck" ] && [ -x "${DEST_ABS}/resize2fs" ] && [ -x "${DEST_ABS}/tune2fs" ]; then
  echo "e2fsck, resize2fs, and tune2fs already exist in ${DEST_ABS}; skipping build."
  exit 0
fi

for cmd in aarch64-linux-gnu-gcc aarch64-linux-gnu-strip make curl tar file; do
  if ! command -v "$cmd" >/dev/null 2>&1; then
    echo "ERROR: required command '$cmd' not found." >&2
    exit 1
  fi
done

WORK="$(mktemp -d)"
trap 'rm -rf "${WORK}"' EXIT

echo "Downloading e2fsprogs v${E2FSPROGS_VER}..."
curl -fsSL -o "${WORK}/e2fsprogs.tar.gz" \
  "https://github.com/tytso/e2fsprogs/archive/refs/tags/v${E2FSPROGS_VER}.tar.gz"
tar -xzf "${WORK}/e2fsprogs.tar.gz" -C "${WORK}"

BUILD_DIR="${WORK}/build"
mkdir -p "${BUILD_DIR}"
cd "${BUILD_DIR}"

echo "Configuring e2fsprogs v${E2FSPROGS_VER} (aarch64 static)..."
CC=aarch64-linux-gnu-gcc \
CFLAGS="-O2" \
LDFLAGS="-static" \
"${WORK}/e2fsprogs-${E2FSPROGS_VER}/configure" \
  --host=aarch64-linux-gnu \
  --disable-nls \
  --disable-uuidd \
  --disable-fsck \
  --disable-defrag \
  --disable-fuse2fs \
  --disable-testio-debug \
  --disable-debugfs \
  --disable-imager \
  --disable-e2initrd-helper \
  --disable-libarchive \
  --disable-elf-shlibs \
  --disable-bsd-shlibs \
  --disable-jbd-debug \
  --disable-blkid-debug \
  --disable-tdb \
  --disable-mmp \
  --without-libintl-prefix

NPROC="$(nproc 2>/dev/null || echo 2)"
echo "Building libraries and tools (-j${NPROC})..."
make -j"${NPROC}" libs
make -j"${NPROC}" -C e2fsck e2fsck LDFLAGS="-static"
make -j"${NPROC}" -C resize resize2fs LDFLAGS="-static"
make -j"${NPROC}" -C misc tune2fs LDFLAGS="-static"

for pair in "e2fsck/e2fsck:e2fsck" "resize/resize2fs:resize2fs" "misc/tune2fs:tune2fs"; do
  src="${pair%%:*}"
  name="${pair##*:}"
  out="${DEST_ABS}/${name}"
  cp "${src}" "${out}"
  aarch64-linux-gnu-strip "${out}" || true
  chmod +x "${out}"
  info="$(file "${out}")"
  echo "  ${name}: ${info}"
  if [[ "${info}" != *"aarch64"* && "${info}" != *"ARM aarch64"* ]]; then
    echo "ERROR: ${name} is not an aarch64 binary!" >&2
    exit 1
  fi
  if [[ "${info}" != *"statically linked"* ]]; then
    echo "ERROR: ${name} is not statically linked!" >&2
    exit 1
  fi
done

echo "Done: installed static aarch64 e2fsck, resize2fs, and tune2fs into ${DEST_ABS}"
