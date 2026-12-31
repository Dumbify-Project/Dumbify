#!/bin/bash
# Add root for apps, with a prompt for each one, to a finished boot.img. Uses Magisk (GPL-3.0), unmodified.
#   root.sh BOOT_IMG        writes BOOT_IMG's folder/boot-root.img. Runs on x86-64 Linux.
# The owner then installs the Magisk app, which shows the prompts: Magisk-*.apk, left next to boot-root.img.
set -euo pipefail
BOOT=$(realpath "${1:?boot.img}"); DIR=$(dirname "$BOOT")
VERSION=31.1
SHA=89cefac0a318afa39fb3880c45c87b036c05bc1ebf02a7a715b7f8d7c26ac6e7      # published with the release on GitHub
APK=$DIR/Magisk-v$VERSION.apk
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT

[ -f "$APK" ] || curl -fL -o "$APK" "https://github.com/topjohnwu/Magisk/releases/download/v$VERSION/Magisk-v$VERSION.apk"
echo "$SHA  $APK" | sha256sum -c -

cd "$W" && unzip -q "$APK"
cp lib/x86_64/libmagiskboot.so magiskboot            # runs here
for n in magiskinit magisk init-ld; do cp "lib/arm64-v8a/lib$n.so" $n; done      # go onto the phone
cp assets/{boot_patch.sh,util_functions.sh,stub.apk} . && chmod +x magiskboot
KEEPVERITY=true KEEPFORCEENCRYPT=true sh ./boot_patch.sh "$BOOT"
mv new-boot.img "$DIR/boot-root.img"
echo "Wrote $DIR/boot-root.img. Install with boot.img first and check the phone starts; then flash boot-root.img."
