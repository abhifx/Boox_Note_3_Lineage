#!/usr/bin/env bash
set -euo pipefail

SRC=/mnt/build/note3-a16
OUT=/mnt/out

if ! findmnt "$OUT" >/dev/null 2>&1; then
    echo "ERROR: $OUT is NOT mounted!"
    exit 1
fi
if ! findmnt "$SRC" >/dev/null 2>&1 && ! findmnt /mnt/build >/dev/null 2>&1; then
    echo "ERROR: /mnt/build is NOT mounted!"
    exit 1
fi

export OUT_DIR=out
# Keep all 89G free on /mnt/out for the first clean systemimage build (skip ccache).
export USE_CCACHE=0
# Cut Go soong_build peak RAM drastically (was 38.7G -> OOM killer at default GOGC=100).
export GOGC=50
export GOMEMLIMIT=18GiB
# Keep parallel link/javac/r8 jobs safe for 22G RAM.
JOBS="${JOBS:-8}"

cd "$SRC"
set +u
. build/envsetup.sh
breakfast lineage_arm64_bvN4-bp4a-userdebug
set -u

echo "==> Starting m systemimage -j$JOBS (GOGC=$GOGC GOMEMLIMIT=$GOMEMLIMIT) at $(date)"
m systemimage -j"$JOBS"
echo "==> Build finished at $(date)"

IMG="$OUT/target/product/generic_arm64/system.img"
if [ ! -f "$IMG" ]; then
    IMG=$(find "$OUT/target/product" -maxdepth 2 -name system.img | head -n 1)
fi
echo "==> Output image: $IMG"
ls -lh "$IMG"
SIZE=$(stat -c%s "$IMG")
echo "system.img bytes=$SIZE (limit 3221225472 = 3.0 GiB)"
debugfs -R "ls -l /" "$IMG" | grep onyxconfig || echo "WARNING: /onyxconfig missing!"
debugfs -R "ls -l /system/etc/firmware" "$IMG" | grep eink_waveform || echo "WARNING: waveform missing!"
debugfs -R "ls -l /system/bin" "$IMG" | grep -E "ebc-bridge|touch-remap|wacom-remap|note3-webview-flags"
df -h "$OUT" /mnt/build
