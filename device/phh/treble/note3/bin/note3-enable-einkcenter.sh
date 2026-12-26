#!/system/bin/sh
# Ensure the Note 3 E-ink Center accessibility service, QS tiles and plugin
# allowlist overlay are active after boot, preserving existing services.
pkg=org.onyx.einkcenter.note3
svc=$pkg/$pkg.EinkAccessibilityService
i=0
while [ $i -lt 30 ]; do
    pm path "$pkg" >/dev/null 2>&1 && break
    sleep 1
    i=$((i + 1))
done
if pm path "$pkg" >/dev/null 2>&1; then
    cur=$(settings get secure enabled_accessibility_services 2>/dev/null | tr -d '\r')
    case ":$cur:" in
        *":$svc:"*) ;;
        *)
            if [ -z "$cur" ] || [ "$cur" = "null" ]; then
                settings put secure enabled_accessibility_services "$svc"
            else
                settings put secure enabled_accessibility_services "$cur:$svc"
            fi
            ;;
    esac
    settings put secure accessibility_enabled 1
    appops set "$pkg" android:write_settings allow >/dev/null 2>&1
    if [ "$(settings get system note3_frontlight_warm 2>/dev/null | tr -d '\r')" = "null" ]; then
        settings put system note3_frontlight_warm 2
    fi
    if [ "$(settings get system screen_brightness 2>/dev/null | tr -d '\r')" = "null" ]; then
        settings put system screen_brightness 128
    fi
fi

if pm path org.b1051c.einkui.allowlist >/dev/null 2>&1; then
    cmd overlay enable --user 0 org.b1051c.einkui.allowlist >/dev/null 2>&1
fi

# Add the E-ink Center / Clean screen QS tiles and make them large once.
marker=/data/misc/note3-eink/qs_tiles_v2
if [ ! -f "$marker" ] && pm path "$pkg" >/dev/null 2>&1; then
    i=0
    while [ $i -lt 30 ]; do
        cur=$(settings get secure sysui_qs_tiles 2>/dev/null | tr -d '\r')
        case "$cur" in *"EinkTile"*) he=1 ;; *) he=0 ;; esac
        case "$cur" in *"RefreshTile"*) hr=1 ;; *) hr=0 ;; esac
        case "$cur" in *"RotateTile"*) hrot=1 ;; *) hrot=0 ;; esac
        [ "$he" = 1 ] && [ "$hr" = 1 ] && [ "$hrot" = 1 ] && break
        case "$cur" in *"EinkTile"*) ;; *) cmd statusbar add-tile "$pkg/.EinkTile" >/dev/null 2>&1 ;; esac
        case "$cur" in *"RefreshTile"*) ;; *) cmd statusbar add-tile "$pkg/.RefreshTile" >/dev/null 2>&1 ;; esac
        case "$cur" in *"RotateTile"*) ;; *) cmd statusbar add-tile "$pkg/.RotateTile" >/dev/null 2>&1 ;; esac
        sleep 1
        i=$((i + 1))
    done
    cmd statusbar set-large-tiles "custom($pkg/.RotateTile),custom($pkg/.EinkTile),custom($pkg/.RefreshTile),internet,bt,dnd,alarm,airplane,controls,wallet,rotation,battery,cast,screenrecord,inversion" >/dev/null 2>&1
    mkdir -p /data/misc/note3-eink
    touch "$marker"
    chmod 666 "$marker"
fi
