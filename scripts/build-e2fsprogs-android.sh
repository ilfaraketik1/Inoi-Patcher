#!/usr/bin/env bash
set -euo pipefail

# Builds statically linked Android bionic (NDK) aarch64 e2fsck, resize2fs, and tune2fs
# from official e2fsprogs v1.47.2 source.
# IMPORTANT: MUST use Android NDK bionic (NOT glibc gcc-aarch64-linux-gnu), because
# Android app seccomp-bpf kills glibc binaries with SIGSYS (exit status 159).

E2FSPROGS_VER="1.47.2"
API_LEVEL="26"
DEST_DIR="${1:-bin/Android/aarch64}"
mkdir -p "${DEST_DIR}"
DEST_ABS="$(cd "${DEST_DIR}" && pwd)"

if [ -x "${DEST_ABS}/e2fsck" ] && [ -x "${DEST_ABS}/resize2fs" ] && [ -x "${DEST_ABS}/tune2fs" ]; then
  if command -v readelf >/dev/null 2>&1 && readelf -n "${DEST_ABS}/e2fsck" 2>/dev/null | grep -q "Android"; then
    echo "Android NDK e2fsck, resize2fs, and tune2fs already exist in ${DEST_ABS}; skipping build."
    exit 0
  fi
  echo "Existing e2fsprogs binaries are not Android NDK builds; rebuilding..."
fi

SDK_ROOT="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
NDK_ROOT="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [ -z "${NDK_ROOT}" ] || [ ! -d "${NDK_ROOT}" ]; then
  if [ -d "${SDK_ROOT}/ndk/26.1.10909125" ]; then
    NDK_ROOT="${SDK_ROOT}/ndk/26.1.10909125"
  elif [ -d "${SDK_ROOT}/ndk" ]; then
    NDK_ROOT="$(find "${SDK_ROOT}/ndk" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n1)"
  fi
fi

if [ -z "${NDK_ROOT}" ] || [ ! -d "${NDK_ROOT}" ]; then
  echo "ERROR: Android NDK not found. Install ndk;26.1.10909125 via sdkmanager." >&2
  exit 1
fi

TOOLCHAIN="${NDK_ROOT}/toolchains/llvm/prebuilt/linux-x86_64/bin"
CC="${TOOLCHAIN}/aarch64-linux-android${API_LEVEL}-clang"
AR="${TOOLCHAIN}/llvm-ar"
RANLIB="${TOOLCHAIN}/llvm-ranlib"
STRIP="${TOOLCHAIN}/llvm-strip"

for tool in "$CC" "$AR" "$RANLIB" "$STRIP"; do
  if [ ! -x "$tool" ]; then
    echo "ERROR: NDK tool missing: $tool" >&2
    exit 1
  fi
done

echo "Using Android NDK: ${NDK_ROOT} (API ${API_LEVEL})"

WORK="$(mktemp -d)"
trap 'rm -rf "${WORK}"' EXIT

echo "Downloading e2fsprogs v${E2FSPROGS_VER}..."
curl -fsSL -o "${WORK}/e2fsprogs.tar.gz" \
  "https://github.com/tytso/e2fsprogs/archive/refs/tags/v${E2FSPROGS_VER}.tar.gz"
tar -xzf "${WORK}/e2fsprogs.tar.gz" -C "${WORK}"

BUILD_DIR="${WORK}/build"
mkdir -p "${BUILD_DIR}"
cd "${BUILD_DIR}"

echo "Configuring e2fsprogs v${E2FSPROGS_VER} (Android aarch64 static bionic)..."
CC="${CC}" \
LD="${CC}" \
AR="${AR}" \
RANLIB="${RANLIB}" \
STRIP="${STRIP}" \
CFLAGS="-O2" \
LDFLAGS="-static" \
ac_cv_func_getrandom=no \
ac_cv_func_getentropy=no \
ac_cv_func_getmntinfo=no \
ac_cv_func_getdtablesize=no \
ac_cv_func_backtrace=no \
ac_cv_func_chflags=no \
ac_cv_func_qsort_r=no \
ac_cv_func_mallinfo2=no \
ac_cv_func_secure_getenv=no \
ac_cv_func___secure_getenv=no \
ac_cv_func_valloc=no \
ac_cv_func_add_key=no \
ac_cv_func_keyctl=no \
ac_cv_func_llseek=no \
"${WORK}/e2fsprogs-${E2FSPROGS_VER}/configure" \
  --host=aarch64-linux-android \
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
  --disable-rpath \
  --disable-backtrace

NPROC="$(nproc 2>/dev/null || echo 2)"
echo "Building libraries and tools (-j${NPROC})..."
make -j"${NPROC}" libs
make -j"${NPROC}" -C e2fsck e2fsck CC="${CC}" LD="${CC}" RDYNAMIC="" LDFLAGS="-static"
make -j"${NPROC}" -C resize resize2fs CC="${CC}" LD="${CC}" RDYNAMIC="" LDFLAGS="-static"
make -j"${NPROC}" -C misc tune2fs CC="${CC}" LD="${CC}" RDYNAMIC="" LDFLAGS="-static"

for pair in "e2fsck/e2fsck:e2fsck" "resize/resize2fs:resize2fs" "misc/tune2fs:tune2fs"; do
  src="${pair%%:*}"
  name="${pair##*:}"
  out="${DEST_ABS}/${name}"
  cp "${src}" "${out}"
  "${STRIP}" "${out}" || true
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
  if command -v readelf >/dev/null 2>&1; then
    if ! readelf -n "${out}" 2>/dev/null | grep -q "Android"; then
      echo "ERROR: ${name} is missing Android ELF note (not built with bionic NDK)!" >&2
      exit 1
    fi
  fi
done

echo "Done: installed static Android NDK aarch64 e2fsck, resize2fs, and tune2fs into ${DEST_ABS}"
