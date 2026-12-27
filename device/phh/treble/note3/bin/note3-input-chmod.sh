#!/system/bin/sh
# SurfaceFlinger starts before boot_completed and the touch/wacom remappers
# create their uinput nodes shortly after it. Keep the input event nodes
# readable by SF so its pen thread and wake loop can open wacom_pen_rot.
# Fast-ink is ON for every app by default (1 0x60000 0) and independent of
# the refresh speed mode; InkCenter can turn it off per app.
if [ ! -e /data/misc/note3-eink/pen ]; then
    mkdir -p /data/misc/note3-eink
    chmod 0777 /data/misc/note3-eink
    echo "1 0x60000 0" > /data/misc/note3-eink/pen
    chmod 0666 /data/misc/note3-eink/pen
fi
# Onyx Note 3 CPU cluster tuning: keep all four big Kryo 260 Gold cores
# available so SF/WebView/app threads are not confined to two active big CPUs
# while the E Ink workers are affinity-pinned to the big cluster.
echo 4 > /sys/devices/system/cpu/cpu4/core_ctl/min_cpus 2>/dev/null
i=0
# uinput event numbers vary between boots (touch-remap/wacom-remap/power-remap
# create event9/10/11+ in any order), so open every event node rather than a
# fixed list: SF runs as system and must be able to open wacom_pen_rot by name.
while [ $i -lt 60 ]; do
    for f in /dev/input/event*; do
        chmod 0666 "$f" 2>/dev/null
    done
    echo 4 > /sys/devices/system/cpu/cpu4/core_ctl/min_cpus 2>/dev/null
    sleep 1
    i=$((i+1))
done
