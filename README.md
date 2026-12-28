# Onyx Boox Note 3 — LineageOS 23.2 (Android 16) E-Ink GSI Overlay

Complete device overlay, patches, manifests, build scripts, and `InkCenter v3.13` source for running **LineageOS 23.2 (`BP4A.251205.006`, Android 16 / SDK 36)** on the **Onyx Boox Note 3** (SD636, `1872×1404` `/dev/ebc`, Android 10 vendor / VNDK 29, Linux `4.4.194`).

> **Note on "whole source code":** Like other LineageOS device repos, this repository contains every Note 3 file, patch, app source, manifest, and script needed to reproduce the build cleanly on top of upstream LineageOS 23.2 + TrebleDroid (rather than mirroring the ~100 GB AOSP tree).

## What Works
- **Native `/dev/ebc` display sink (`EinkEpdSink`)** directly inside `SurfaceFlinger`:
  - 7 refresh modes: `quality`, `regal` (`GLD16`), `balanced`, `fast`, `xmode`, `du`, `a2`
  - Smooth `14×14` stock void-and-cluster blue-noise ordered dithering (`dither=2`, `ebc_dither=0`)
  - Per-refresh-mode `page_refresh` counter (e.g. `Regal=20`, `Balanced=15`, `A2=10`)
  - Clean `GC16` full-screen refresh (`40–60 ms` idle)
  - Zero random Recents/Home/QS flashing (`motion_settle_ms=0`)
- **Separate low-latency Wacom pen fast-ink path** (independent of refresh speed mode):
  - `scheme=3` (`SCRIBBLE`) + `w=1` (`DU`) + `0x60000`, `first=0–1 ms` on tested strokes
  - `scheme_hold_ms=1500` + `hold_wave=1` (eliminates kernel stalls between strokes)
  - Final pen-up coordinates/tail flushed before stroke end; pen resync strictly uses a
    post-pen-up app frame (bounded `fresh_luma_ms=450`) with urgent final-frame capture
  - One resync per stroke, stale pre-pen-up luma discarded, older queued lumas dropped at
    pen resync so tails cannot be reverted; dropped frames force a full-frame resync
  - App-switch ghosting fix: the post-pen scheme hold applies only to small partial frames,
    so app-switch/full updates use the normal scheme and waveform; after a foreground app
    change settles, one full-screen GC16 cleanup from the live shadow clears previous-app
    ghosting before pen strokes (visible around fast DU ink updates)
  - Handwrite-buffer sync before the first `0x60000` pen update after normal updates, so
    previous-app pixels cannot appear along new strokes
  - Race/hardening fixes: pending-damage union, display-on full-frame guard,
    clean-shadow pen-sequence guard, and guarded `0x7006` scheme ioctls
  - Optional shadow/luma diagnostics behind `debug.sf.eink_sink.dump_ebc` (off by default)
  - Cumulative `mPenBg`/`mPenCleanBg` shadows, clean-shadow fallback for static screens,
    and a2 fast full-frame baseline to avoid blocking raw pen on mode changes
  - `InkCenter` master **Low-latency pen: ON/OFF** toggle in the floating panel plus
    per-app fast-ink toggles (ON by default for every app, explicit off respected)
- **`InkCenter v3.13` (`org.onyx.einkcenter.note3`, versionCode 25)** — full Java/XML source included:
  - Per-app refresh mode & per-app fast-ink toggle (default ON for all apps)
  - Floating E-ink Center panel: master **Low-latency pen ON/OFF** toggle and media **Volume** slider
  - Per-refresh-mode `page_refresh` settings
  - Quick Settings tiles (`E-ink Center` with live mode subtitle, `Clean screen`, `Rotate`)
  - System UI / QS / Shade / Recents fast-mode boost (`A2`)
  - Dual frontlight control (`onyx_bl_br`, `onyx_bl_ct`) with presets & boot restore
  - Native sleep-screen overlay & weather view
  - Back-button gestures (`Back`, `Home`, `Recents`, **`Page next`**, **`Page previous`**, `Volume Up/Down`, `Open E-ink Center`, `E-ink refresh`, `Toggle sleep screen`, `Lock`)
- **Touch / palm rejection:** `touch-remap` v2 tracks per-slot contacts and rejects palm touches while the Wacom pen is hovering or drawing (`BTN_TOOL_BRUSH` `0x142`, `BTN_TOOL_PENCIL` `0x143`, `BTN_TOOL_AIRBRUSH` `0x144`), releasing touches cleanly after pen-up.
- **Hardware & daily UX:** Wi-Fi (5 GHz), Bluetooth, audio, USB MTP/ADB, WebView (`133.x`), `wacom-remap`, `touch-remap`, `power-remap`, rotation, split-screen, transient taskbar.

## Repository Layout
- `device/phh/treble/note3/` — product makefile (`note3.mk`), props (`note3.prop`), init (`onyx-shims.rc`), helper scripts, remapper binaries (plus `src/touch-remap.c` source), `eink_waveform.wbf`, fonts, `EinkUiShade`/`EinkUiAllowlist`, and full `app/InkCenter/` v3.13 source + prebuilt APK
- `patches/frameworks_native/` — `0001`–`0005` (`EinkEpdSink`, cached client target, boot `/dev/ebc` retry, pen fast-ink/dither fixes, latest pen robustness, handwrite-buffer sync, race fixes + 14×14 blue-noise dithering refresh)
- `patches/frameworks_base/` — SystemUI E-ink brightness slider & QS fragment adjustments
- `patches/device_phh_treble/` — `board-base.mk` (`/onyxconfig`) and `lineage_arm64_bvN4.mk` hook
- `manifests/` — `.repo/local_manifests/` files (`manifest.xml`, `note3-slim.xml`)
- `scripts/` — `setup-note3-a16-tree.sh`, `build-note3-a16.sh`, `install-note3-overlay.sh`
- `docs/` — `BASE_COMMITS.txt`, `apply-gsi-patches.log`, `koreader-plugin-setup.md`, `RELEASE-1.1.0.md`
- `patches/koreader/` — Android stylus tool-type backport for KOReader v2026.07.1 and the matching Ink Away pen-types patch

## Rebuilding from Scratch
1. Initialize & sync LineageOS 23.2 + local manifests (`scripts/setup-note3-a16-tree.sh`).
2. Check base commits in `docs/BASE_COMMITS.txt` and `docs/apply-gsi-patches.log`.
3. Copy `device/phh/treble/note3/` into your tree and apply:
   ```bash
   git -C device/phh/treble apply patches/device_phh_treble/*.patch
   git -C frameworks/native apply patches/frameworks_native/*.patch
   git -C frameworks/base apply patches/frameworks_base/*.patch
   ```
4. Build `systemimage` using `scripts/build-note3-a16.sh` (`lunch lineage_arm64_bvN4-bp4a-userdebug`).
5. Rebuild `InkCenter` standalone anytime:
   ```bash
   cd device/phh/treble/note3/app/InkCenter && ./build.sh
   ```

## Installing Release `1.1.0` Assets

Release `1.1.0` is the current build on `main` (InkCenter v3.13, latest
pen-path fixes, dithering refresh, and `touch-remap` v2 + brush fix). The older
`1.0.0` release is kept for rollback.

Release `1.1.0` contains:
- `lineage-23.2-note3-a16-v1.1.0-system.img.zst` (961 MiB → `2.5 GiB` raw ext4) — single all-in-one **vanilla** flashable `system` image with latest `surfaceflinger`, `touch-remap`, `SystemUI.apk`, `InkCenter v3.13`, `EinkUiShade`/`EinkUiAllowlist`, `NotoSans-VF` fonts, remappers, scripts, `onyx-shims.rc`, `eink_waveform.wbf`, and clean `build.prop` (no GApps included; `ebc-bridge` removed; `surfaceflinger` properly labeled `surfaceflinger_exec`)
- `vendor-patch-note3-v1.1.0.img.zst` (`172 MiB` → `800 MiB` raw ext4) — companion patched Note 3 `vendor` image (byte-identical to v1.0.0's vendor patch)
- `note3-a16-v1.1.0-allied.tar.gz` (`4.8 MB`) — allied overlay bundle with `SHA256SUMS.txt`
- `surfaceflinger-note3-a16-v1.1.0` (`9.4 MB`) — standalone `surfaceflinger` binary (`687e7aaa3f7488a5eb4b582225a2edec952451950cf4dba31a53d3aa82211e5f`)
- `InkCenter-v3.13.apk` (`65 KB`) — standalone `InkCenter v3.13` APK (`1ef49769fec9deb61886e827b4fa32f172a8924165a606b704237854cf234310`)
- `SHA256SUMS.txt` — SHA-256 checksums for every release asset

Verify checksums, decompress, and flash (after backing up your existing partitions):
```bash
sha256sum -c SHA256SUMS.txt
zstd -d lineage-23.2-note3-a16-v1.1.0-system.img.zst
zstd -d vendor-patch-note3-v1.1.0.img.zst
# Flash system & vendor to Note 3 (fastboot/EDL depending on your setup)
# Optional: if you later want extra space on / for GApps, grow the 2.5 GiB fs
# to match Note 3's 3.0 GiB system partition (e2fsck -f + resize2fs).
```

Or hot-apply just the allied overlay onto an already-running Note 3 GSI (via `su`):
```bash
./scripts/install-note3-overlay.sh note3-a16-v1.1.0-allied.tar.gz <ADB_SERIAL>
```

## Key Verified Props (`note3.prop` / `onyx-shims.rc`)
- `debug.sf.eink_render=2` (`< 3` disables HiBreak shader pass so quantization happens once inside `EinkEpdSink`)
- `debug.sf.eink_sink.ebc_dither=0` (uses CPU `14×14` stock blue-noise ordered dithering)
- `debug.sf.eink_sink.motion_settle_ms=0` (avoids unsolicited full-screen flashes)
- `debug.sf.eink_pen.scheme=3`, `wave=1`, `resync_wave=1`, `scheme_hold_ms=1500`, `hold_wave=1`
- `debug.sf.eink_pen.fresh_luma_ms=450`, `capture_grace_ms=650`, `partial_resync=true`

## Known Issues / Notes
- **SELinux is `Permissive`** (`androidboot.selinux=permissive` in stock kernel cmdline; `surfaceflinger`, `InkCenter`, and vendor HAL binder calls rely on permissive mode).
- **`ro.adb.secure=0`** in `note3.mk` (dev/userdebug convenience — remove before public hardening).
- **Saber `1.38.0` (`com.adilhanney.saber`)** occasionally crashes with `SIGSEGV` in `libflutter.so` (`1.raster`, null deref at `0xa649e4`, `GL_TEXTURE_2D`/`RGBA8888`) — upstream Flutter/GLES vs Adreno 509 vendor driver issue, not `EinkEpdSink`.
- **No camera hardware:** disable `org.lineageos.aperture` (crashes with `Available cameras: 0`).
- **Minor kernel log noise:** stock kernel routinely logs `onyx epdc reject MSMFB_MDP_PP cmd for fb[0]`.
- `com.android.nfc` (`persistent=true`) spawns on boot despite no NFC hardware (harmless, `0%` CPU).
