#!/bin/sh
set -eu

APP_ROOT=/srv/app
CURRENT_LINK="$APP_ROOT/current"
SOURCE="$APP_ROOT/holding/mobile-apks-v33"
STAMP="$(date -u +%Y%m%d-%H%M%S)"
RELEASE="$APP_ROOT/releases/${STAMP}-member-android-v33"
OLD_RELEASE="$(readlink -f "$CURRENT_LINK")"
APK_FILE=Tereka.apk
MANIFEST=MEMBER_SHA256SUMS.txt

test -s "$SOURCE/$APK_FILE"
test -s "$SOURCE/$MANIFEST"
test -s "$SOURCE/RELEASE.md"

echo "==> Verifying uploaded Member APK"
cd "$SOURCE"
sha256sum -c "$MANIFEST"

echo "==> Preparing immutable Member APK release $RELEASE"
mkdir -p "$RELEASE"
cp -a "$OLD_RELEASE/." "$RELEASE/"
mkdir -p "$RELEASE/dist-vite/downloads"
cp "$SOURCE/$APK_FILE" "$RELEASE/dist-vite/downloads/$APK_FILE"
cp "$SOURCE/$MANIFEST" "$RELEASE/dist-vite/downloads/SHA256SUMS.txt"
cp "$SOURCE/RELEASE.md" "$RELEASE/dist-vite/downloads/RELEASE.md"
cd "$RELEASE/dist-vite/downloads"
sha256sum -c SHA256SUMS.txt
ln -sfn "$RELEASE" "$CURRENT_LINK"

cd "$CURRENT_LINK"
COMPOSE="docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml"

rollback() {
    echo "ERROR: Member APK publication failed; restoring previous release" >&2
    ln -sfn "$OLD_RELEASE" "$CURRENT_LINK"
    cd "$CURRENT_LINK"
    $COMPOSE up -d --no-deps --force-recreate caddy || true
}

echo "==> Recreating Caddy with the Member APK download"
if ! $COMPOSE up -d --no-deps --force-recreate caddy; then
    rollback
    exit 1
fi

echo "==> Waiting for public Member APK download"
ok=0
i=1
while [ "$i" -le 30 ]; do
    if curl -fsS -o /dev/null https://globalntereka.com/downloads/Tereka.apk \
        && curl -fsS -o /dev/null https://globalntereka.com/downloads/SHA256SUMS.txt \
        && curl -fsS -o /dev/null https://globalntereka.com/downloads/RELEASE.md; then
        ok=1
        break
    fi
    sleep 3
    i=$((i + 1))
done
if [ "$ok" -ne 1 ]; then
    rollback
    exit 1
fi

echo "==> Verifying public Member APK bytes"
VERIFY_DIR="$(mktemp -d)"
if ! curl -fsS https://globalntereka.com/downloads/Tereka.apk -o "$VERIFY_DIR/Tereka.apk"; then
    rm -f "$VERIFY_DIR/Tereka.apk"
    rmdir "$VERIFY_DIR"
    rollback
    exit 1
fi
if ! (cd "$VERIFY_DIR" && sha256sum -c "$SOURCE/$MANIFEST"); then
    rm -f "$VERIFY_DIR/Tereka.apk"
    rmdir "$VERIFY_DIR"
    rollback
    exit 1
fi
rm -f "$VERIFY_DIR/Tereka.apk"
rmdir "$VERIFY_DIR"

curl -fsSI https://globalntereka.com/downloads/Tereka.apk | grep -iE 'HTTP/|content-length|content-type'
curl -fsS https://globalntereka.com/actuator/health/readiness
echo
$COMPOSE ps caddy backend
echo "MEMBER_APK=https://globalntereka.com/downloads/Tereka.apk"
echo "CHECKSUMS=https://globalntereka.com/downloads/SHA256SUMS.txt"
echo "RELEASE_NOTES=https://globalntereka.com/downloads/RELEASE.md"
echo "RELEASE=$RELEASE"
echo "OLD_RELEASE=$OLD_RELEASE"
echo "PUBLISH_OK=yes"
