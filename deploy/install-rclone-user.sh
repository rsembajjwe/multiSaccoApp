#!/bin/sh
set -eu

INSTALL_DIR="${INSTALL_DIR:-${HOME}/.local/bin}"
DOWNLOAD_ROOT="${RCLONE_DOWNLOAD_ROOT:-https://downloads.rclone.org}"
architecture="$(uname -m)"
case "$architecture" in
    x86_64|amd64) archive_arch="amd64" ;;
    aarch64|arm64) archive_arch="arm64" ;;
    *)
        echo "Unsupported server architecture: $architecture" >&2
        exit 1
        ;;
esac

command -v curl >/dev/null
command -v python3 >/dev/null
command -v sha256sum >/dev/null

work_dir="$(mktemp -d)"
cleanup() { rm -rf "$work_dir"; }
trap cleanup EXIT HUP INT TERM

version="$(curl -fsSL --proto '=https' --tlsv1.2 "${DOWNLOAD_ROOT}/version.txt" | tr -d '\r' | awk 'NR=1 { print $NF }')"
case "$version" in
    v[0-9]*.[0-9]*.[0-9]*) ;;
    *)
        echo "Invalid rclone release version: $version" >&2
        exit 1
        ;;
esac

release_root="${DOWNLOAD_ROOT}/${version}"
archive_name="rclone-${version}-linux-${archive_arch}.zip"
archive_path="${work_dir}/${archive_name}"
checksum_path="${work_dir}/SHA256SUMS"

curl -fsSL --proto '=https' --tlsv1.2 \
    "${release_root}/${archive_name}" -o "$archive_path"
curl -fsSL --proto '=https' --tlsv1.2 \
    "${release_root}/SHA256SUMS" -o "$checksum_path"

expected_checksum="$(awk -v name="$archive_name" '$2 == name { print $1 }' "$checksum_path")"
actual_checksum="$(sha256sum "$archive_path" | awk '{ print $1 }')"
test -n "$expected_checksum"
if [ "$expected_checksum" != "$actual_checksum" ]; then
    echo "rclone archive checksum verification failed." >&2
    exit 1
fi

python3 - "$archive_path" "${work_dir}/rclone" <<'PY'
import shutil
import sys
import zipfile

archive, target = sys.argv[1:]
with zipfile.ZipFile(archive) as package:
    members = [name for name in package.namelist() if name.count("/") == 1 and name.endswith("/rclone")]
    if len(members) != 1:
        raise SystemExit("Expected exactly one rclone binary in the release archive")
    with package.open(members[0]) as source, open(target, "wb") as destination:
        shutil.copyfileobj(source, destination)
PY

mkdir -p "$INSTALL_DIR"
chmod 700 "$INSTALL_DIR"
install -m 755 "${work_dir}/rclone" "${INSTALL_DIR}/rclone"
"${INSTALL_DIR}/rclone" version | sed -n '1p'
echo "RCLONE_INSTALL=PASS"
echo "RCLONE_BIN=${INSTALL_DIR}/rclone"
