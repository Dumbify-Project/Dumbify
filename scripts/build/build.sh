#!/bin/bash
# Build Dumbify OS for the OnePlus 9. Run on the server, as the builder user, inside tmux.
#
#   build.sh plain      LineageOS with no changes, to prove the server works
#   build.sh            Dumbify OS
#
# TREE  where the Android source goes (default ~/android)
# Without signing keys in vendor/lineage-priv/keys the result uses public test keys: fine to try, not to keep.
set -euo pipefail
REPO=$(cd "$(dirname "$0")/../.." && pwd)
TREE=${TREE:-$HOME/android}
PLAIN=; [ "${1:-}" = plain ] && PLAIN=1
APK=$REPO/vendor-extra/launcher/DumbifyLauncher.apk

if [ -z "$PLAIN" ]; then
    # The launcher needs the Android SDK, so it is made beforehand: see README.md, "The launcher".
    [ -f "$APK" ] || { echo "Missing $APK. README.md says how to make it."; exit 1; }
    [ -f "$REPO/vendor-extra/bootanimation/bootanimation.zip" ] || python3 "$REPO/vendor-extra/bootanimation/make.py"
fi

mkdir -p "$TREE" && cd "$TREE"
[ -d .repo ] || repo init -u https://github.com/LineageOS/android.git -b lineage-24.0 --git-lfs --no-clone-bundle --depth=1
mkdir -p .repo/local_manifests && cp "$REPO/manifest/dumbify.xml" .repo/local_manifests/

# Take our patches off before syncing, so that syncing never meets a changed file.
unpatch() { while read -r p; do [ -d "$p" ] && git -C "$p" reset -q --hard && git -C "$p" clean -fdq; done < <(patched); }
patched() { (cd "$REPO/patches" && find . -name '*.patch' -exec dirname {} \; | sed 's|^\./||' | sort -u); }
unpatch
repo sync -c -j"$(( $(nproc) < 16 ? $(nproc) : 16 ))" --force-sync --no-clone-bundle --no-tags
rm -rf vendor/extra

if [ -z "$PLAIN" ]; then
    mkdir -p vendor/extra && rsync -a "$REPO/vendor-extra/" vendor/extra/
    while read -r p; do
        for f in "$REPO/patches/$p"/*.patch; do echo "patch: $p $(basename "$f")"; git -C "$p" apply --index "$f"; done
    done < <(patched)
    # LineageOS decides these two before it reads vendor/extra/product.mk, so they have to come from here.
    export WITH_SU=true                             # root over USB. Root for apps: root.sh
    export TARGET_UNOFFICIAL_BUILD_ID=DumbifyOS     # goes in the version and the file name
fi

export USE_CCACHE=1 CCACHE_EXEC=/usr/bin/ccache
set +u; source build/envsetup.sh; breakfast lemonade
[ -d vendor/lineage-priv/keys ] || echo "NOTE: no signing keys, so this build uses public test keys."
time mka bacon
set -u

echo; ls -la "$OUT"/lineage-24.0-*.zip "$OUT"/{boot,dtbo,vbmeta,vendor_boot}.img
[ -n "$PLAIN" ] || echo "Next: scripts/build/check_build.sh \"$OUT\", then scripts/build/root.sh \"$OUT/boot.img\""
