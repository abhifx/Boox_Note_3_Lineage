#!/usr/bin/env bash
# Note 3 Android 16 GSI source tree initializer (Phase 0 -> 1 prep).
# Uses LineageOS 23.2 + MisterZtr/treble_manifest + prebuilts/vndk/v29
# so all Hibreak_S_BW_LineageOS (patches/hbp/* + trebledroid-staging/*) apply cleanly.
#
# Prerequisites (run once with sudo):
#   sudo pacman -S --needed gperf
#   sudo mkdir -p /mnt/build/note3-a16 /mnt/out
#   sudo chown abhifx:abhifx /mnt/build/note3-a16
#   sudo truncate -s 120G /mnt/windows/note3-out.ext4
#   sudo mkfs.ext4 -q /mnt/windows/note3-out.ext4
#   sudo mount -o loop /mnt/windows/note3-out.ext4 /mnt/out
#   sudo chown abhifx:abhifx /mnt/out
set -euo pipefail

SRC=/mnt/build/note3-a16
OUT=/mnt/out
REFS=/mnt/windows/note3-refs
HBP="$REFS/Hibreak_S_BW_LineageOS"

if [ ! -w "$SRC" ]; then
    echo "ERROR: $SRC is not writable by $(whoami). Run prerequisite sudo commands first."
    exit 1
fi
if [ ! -w "$OUT" ]; then
    echo "ERROR: $OUT is not writable by $(whoami). Run prerequisite sudo commands first."
    exit 1
fi

if ! git config --global user.name >/dev/null; then
    echo "WARNING: git user.name unset; setting temporary build identity"
    git config --global user.name "note3-build"
    git config --global user.email "note3-build@localhost"
fi

cd "$SRC"

if [ ! -d .repo ]; then
    echo "==> Initializing LineageOS 23.2 repo (shallow --depth=1)"
    repo init -u https://github.com/LineageOS/android.git -b lineage-23.2 --depth=1 --git-lfs
fi

if [ ! -d .repo/local_manifests ]; then
    echo "==> Cloning MisterZtr/treble_manifest (lineage-23.2)"
    git clone --depth=1 https://github.com/MisterZtr/treble_manifest.git .repo/local_manifests -b lineage-23.2
fi

cat > .repo/local_manifests/note3-vndk29.xml <<'XML'
<?xml version="1.0" encoding="UTF-8"?>
<manifest>
  <remote name="td-n3" fetch="https://github.com/TrebleDroid/" />
  <project path="prebuilts/vndk/v29" name="platform_prebuilts_vndk_v29" remote="td-n3" revision="android-16.0.0_r2-td" clone-depth="1" />
</manifest>
XML

echo "==> Syncing source tree (this takes a while; resumable if interrupted)"
repo sync --force-sync --optimized-fetch --no-tags --no-clone-bundle --prune -j8

echo "==> Ready! Next steps:"
echo "  1. Apply trebledroid + trebledroid-staging patches from $HBP/third_party/lineageos-gsi-hbpc/patches/"
echo "  2. Apply Note 3 core fixes (/onyxconfig, eink_waveform.wbf, TeleService removal, note3-webview-flags.sh)"
echo "  3. Apply Hibreak native/base patches (skipping MTK/gray_helper/fingerprint/IR/output-window)"
echo "  4. Build with: export OUT_DIR=$OUT USE_CCACHE=1 CCACHE_COMPRESS=1"
echo "     . build/envsetup.sh && breakfast lineage_arm64_bvN4-bp4a-userdebug && make systemimage -j16"
