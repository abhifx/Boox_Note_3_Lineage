# Onyx Boox Note 3 overlay for LineageOS 23.2 GSI (lineage_arm64_bvN4)
TARGET_SYSTEM_PROP += device/phh/treble/note3/note3.prop

# Live TD16 GSI had ro.adb.secure=0; keep adb usable over USB without RSA prompt.
# Onyx manufacturer/brand for Onyx app device checks (NeoReader etc.).
PRODUCT_SYSTEM_PROPERTIES += \
    ro.adb.secure=0 \
    ro.product.system.brand=ONYX \
    ro.product.system.manufacturer=ONYX

# Root: phh-su daemon + AOSP su (installs /system/xbin/su, mode 04750).
PRODUCT_PACKAGES += \
    phh-su \
    su \
    InkCenter \
    EinkUiShade \
    EinkUiAllowlist

# fstab.qcom mounts the onyxconfig partition at /onyxconfig; without this
# root dir mount_all fails, init never queues "nonencrypted", class main
# (installd/gatekeeperd) never starts, and system_server crash-loops.
BOARD_ROOT_EXTRA_FOLDERS += onyxconfig


PRODUCT_COPY_FILES += \
    device/phh/treble/note3/fonts/NotoSans-VF.ttf:$(TARGET_COPY_OUT_SYSTEM)/fonts/NotoSans-VF.ttf \
    device/phh/treble/note3/fonts/NotoSans-Italic-VF.ttf:$(TARGET_COPY_OUT_SYSTEM)/fonts/NotoSans-Italic-VF.ttf \
    device/phh/treble/note3/firmware/eink_waveform.wbf:$(TARGET_COPY_OUT_SYSTEM)/etc/firmware/eink_waveform.wbf \
    device/phh/treble/note3/bin/wacom-remap:$(TARGET_COPY_OUT_SYSTEM)/bin/wacom-remap \
    device/phh/treble/note3/bin/touch-remap:$(TARGET_COPY_OUT_SYSTEM)/bin/touch-remap \
    device/phh/treble/note3/bin/power-remap:$(TARGET_COPY_OUT_SYSTEM)/bin/power-remap \
    device/phh/treble/note3/bin/note3-webview-flags.sh:$(TARGET_COPY_OUT_SYSTEM)/bin/note3-webview-flags.sh \
    device/phh/treble/note3/bin/note3-frontlight-restore.sh:$(TARGET_COPY_OUT_SYSTEM)/bin/note3-frontlight-restore.sh \
    device/phh/treble/note3/bin/note3-input-chmod.sh:$(TARGET_COPY_OUT_SYSTEM)/bin/note3-input-chmod.sh \
    device/phh/treble/note3/bin/note3-enable-einkcenter.sh:$(TARGET_COPY_OUT_SYSTEM)/bin/note3-enable-einkcenter.sh \
    device/phh/treble/note3/init/onyx-shims.rc:$(TARGET_COPY_OUT_SYSTEM)/etc/init/onyx-shims.rc
