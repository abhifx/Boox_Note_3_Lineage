#!/system/bin/sh
# Restore the Onyx dual frontlight after boot. The backlight sysfs nodes do not
# survive a reboot, and the vendor lights HAL does not know about them, so the
# values saved by the Ink Center app are replayed here from init.
CFG=/data/misc/note3-eink
for node in onyx_bl_br onyx_bl_ct; do
    case $node in
        onyx_bl_br) f=$CFG/frontlight_br ;;
        onyx_bl_ct) f=$CFG/frontlight_ct ;;
    esac
    if [ -f "$f" ]; then
        cat "$f" > /sys/class/backlight/$node/brightness 2>/dev/null
    fi
done
