#!/usr/bin/env bash
# Hot-install the Note 3 v1.0.0 allied overlay archive onto a rooted device.
# Usage: ./install-note3-overlay.sh note3-a16-v1.0.0-allied.tar.gz [ADB_SERIAL]
set -euo pipefail

TARBALL="${1:?Usage: $0 <allied.tar.gz> [ADB_SERIAL]}"
SERIAL="${2:-}"
ADB=(adb)
[ -n "$SERIAL" ] && ADB=(adb -s "$SERIAL")

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
tar -xzf "$TARBALL" -C "$TMP"

"${ADB[@]}" push "$TMP/system" /data/local/tmp/note3-overlay-stage >/dev/null
"${ADB[@]}" shell "su 0 sh -c '
set -e
mount -o remount,rw /
for f in /data/local/tmp/note3-overlay-stage/bin/*; do
    b=\$(basename \"\$f\")
    cp \"\$f\" \"/system/bin/\$b.new\"
    if [ \"\$b\" = surfaceflinger ]; then chown root:root \"/system/bin/\$b.new\"; else chown root:shell \"/system/bin/\$b.new\"; fi
    chmod 0755 \"/system/bin/\$b.new\"
    chcon u:object_r:system_file:s0 \"/system/bin/\$b.new\"
    mv -f \"/system/bin/\$b.new\" \"/system/bin/\$b\"
done
cp /data/local/tmp/note3-overlay-stage/etc/init/onyx-shims.rc /system/etc/init/onyx-shims.rc.new
chown root:root /system/etc/init/onyx-shims.rc.new
chmod 0644 /system/etc/init/onyx-shims.rc.new
chcon u:object_r:system_file:s0 /system/etc/init/onyx-shims.rc.new
mv -f /system/etc/init/onyx-shims.rc.new /system/etc/init/onyx-shims.rc

cp /data/local/tmp/note3-overlay-stage/etc/firmware/eink_waveform.wbf /system/etc/firmware/eink_waveform.wbf
chmod 0644 /system/etc/firmware/eink_waveform.wbf

mkdir -p /system/priv-app/InkCenter
cp /data/local/tmp/note3-overlay-stage/priv-app/InkCenter/InkCenter.apk /system/priv-app/InkCenter/InkCenter.apk.new
chown root:root /system/priv-app/InkCenter/InkCenter.apk.new
chmod 0644 /system/priv-app/InkCenter/InkCenter.apk.new
chcon u:object_r:system_file:s0 /system/priv-app/InkCenter/InkCenter.apk.new
mv -f /system/priv-app/InkCenter/InkCenter.apk.new /system/priv-app/InkCenter/InkCenter.apk
rm -rf /system/priv-app/InkCenter/oat /data/local/tmp/note3-overlay-stage
sync
mount -o remount,ro / || true
echo Done. Reboot or run stop && sleep 1 && start to activate.
'"
