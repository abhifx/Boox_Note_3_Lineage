# Release v1.1.0 — 2026-12-28

Onyx Boox Note 3 — LineageOS 23.2 (Android 16) E-Ink GSI overlay and
flashable firmware update.

## Release assets

| Asset | Size (bytes) | SHA-256 |
|---|---:|---|
| `lineage-23.2-note3-a16-v1.1.0-system.img.zst` | 1,007,622,480 | `3444271eeeca00258dbce532ceea517bd368e2512fb60607e588de91ca372eb9` |
| `vendor-patch-note3-v1.1.0.img.zst` | 180,394,764 | `e8b1f850d680534fb765ba80dcd0a7d99f93bb6f52e5802f5c5a97b4c1aa9c81` |
| `note3-a16-v1.1.0-allied.tar.gz` | 4,938,682 | `1b5a59152fbda88c2246732ee292463173c0fb74ff5784da84778effb6c9090e` |
| `surfaceflinger-note3-a16-v1.1.0` | 9,831,392 | `687e7aaa3f7488a5eb4b582225a2edec952451950cf4dba31a53d3aa82211e5f` |
| `InkCenter-v3.13.apk` | 66,172 | `1ef49769fec9deb61886e827b4fa32f172a8924165a606b704237854cf234310` |
| `SHA256SUMS.txt` | 492 | `29141b3872fa74fb27b59edb24e99dffa4499af4f5cd20f0225a98945a48cce3` |

`vendor-patch-note3-v1.1.0.img.zst` is byte-identical to
`vendor-patch-note3-v1.0.0.img.zst` (same Note 3 vendor patch; renamed for the
v1.1.0 release). `SHA256SUMS.txt` contains the same hashes in `sha256sum`
format.

## What changed since v1.0.0

### Low-latency pen path (`frameworks/native` patch 0005)
- **Handwrite-buffer sync**: before the first raw `0x60000` pen update after
  normal `0x20000` updates, the sink syncs the dirty hardware handwrite buffer
  from the clean shadow so previous-app pixels cannot appear along new strokes.
- **App-switch ghosting fix**: the post-pen scheme hold applies only to small
  partial frames, so app-switch/full updates use the normal scheme and
  waveform; after a foreground app change settles, one full-screen GC16
  cleanup from the live shadow clears previous-app ghosting before pen strokes.
- **Final pen-up tail**: the final pen packet's coordinates are drawn before
  the stroke ends, and the post-pen resync waits up to `fresh_luma_ms=450` for
  a genuinely post-pen-up app frame (captured urgently for
  `capture_grace_ms=650`), rejecting stale pre-pen-up frames and dropping older
  queued lumas during only the pen resync.
- **Race/hardening fixes**: pending damage union while a capture is pending,
  display-on full-frame guard, clean-shadow pen-sequence guard, and guarded
  `0x7006` scheme ioctls.

### Dithering / render path
- Exact stock Note 3 **14×14 void-and-cluster blue-noise** matrix in both the
  `EinkEpdSink` CPU dither path and the `SkiaRenderEngine` 16-level shader
  path, with `clean_skip` handling for the panel's broken mid-grey waveform
  levels and linear `[0, white16]` tone span (no 0.05 shadow crush).

### InkCenter v3.13
- Floating E-ink Center panel adds the master **Low-latency pen: ON/OFF**
  toggle and media **Volume** slider.
- Per-app fast-ink defaults ON for every app (explicit per-app off respected);
  versionCode 25.

### Touch / palm rejection (`touch-remap` v2 + brush fix)
- Per-slot active-contact tracking, larger packet/output buffers, and a
  non-grabbing Wacom listener with palm grace suppression.
- Correctly handles the Note 3 Wacom `BTN_TOOL_BRUSH` (`0x142`) hover tool
  used by Saber, plus `BTN_TOOL_PENCIL` (`0x143`) and `BTN_TOOL_AIRBRUSH`
  (`0x144`), so palms are rejected while the pen is hovering or drawing.

### All-in-one system image
- Rebuilt from the verified v1.0.0 system image with the latest
  `surfaceflinger`, `touch-remap`, `InkCenter` v3.13, `onyx-shims.rc`
  (`fresh_luma_ms=450`, `capture_grace_ms=650`), `note3-input-chmod.sh`
  (fast-ink default ON for all apps), and the `EinkUiShade` /
  `EinkUiAllowlist` overlay APKs added under `/system/app`. `build.prop` also
  carries `ro.radio.noril=yes` and `persist.traced.enable=0` from
  `note3.prop`. The image remains a vanilla Android 16 system image with no
  GApps.

## Verification performed

- `zstd -t` and `e2fsck -fn` clean on the final image.
- All embedded files verified against the standalone assets and repository:
  - `/system/bin/surfaceflinger` — `687e7aaa3f7488a5eb4b582225a2edec952451950cf4dba31a53d3aa82211e5f`
  - `/system/bin/touch-remap` — `0cf926ef92abfa6d8c0c9818edf58e393c51a06a60a2404dfffdf846bf3553df`
  - `/system/priv-app/InkCenter/InkCenter.apk` — `1ef49769fec9deb61886e827b4fa32f172a8924165a606b704237854cf234310`
  - `/system/etc/init/onyx-shims.rc` — `8439d4caef0510ede7bc0e9dfccfa78b01907b87c402b55a18fd458a1f1e9ba4`
  - `/system/bin/note3-input-chmod.sh` — `91071944d6abbc928d98c0352ee506f56fcbcfac4e7a8c16201ecf49ed882ef3`
  - `/system/app/EinkUiShade/EinkUiShade.apk` — `2a3bdff59193433d18d8f6e98a7f341a42c4dd70063e8402a25d66ecda74d291`
  - `/system/app/EinkUiAllowlist/EinkUiAllowlist.apk` — `7ded0da5fc3299be836031dc01b236b36f7396d1db5fb7445748b2988c0aca51`
- The underlying component fixes were verified on Note 3 `C334D18C` during
  2026-12-27/28 (pen hwbuf sync and race fixes, InkCenter 3.13 panel controls,
  touch-remap palm rejection and brush-tool hover behavior).

## Installing

Back up existing partitions first. Verify and decompress:

```bash
sha256sum -c SHA256SUMS.txt
zstd -d lineage-23.2-note3-a16-v1.1.0-system.img.zst
zstd -d vendor-patch-note3-v1.1.0.img.zst
```

Flash the decompressed `system` and companion `vendor` images to the Note 3
(fastboot/EDL depending on your setup). The raw system image is 2.5 GiB; it
can be grown to the Note 3's 3.0 GiB system partition later with
`e2fsck -f` + `resize2fs` if extra space is needed.

Or hot-apply just the allied overlay onto an already-running Note 3 GSI (via
`su`):

```bash
./scripts/install-note3-overlay.sh note3-a16-v1.1.0-allied.tar.gz <ADB_SERIAL>
```

## Notes

- No proprietary MediaTek/Onyx APKs or stock dumps are included in the release.
- SELinux remains permissive on this GSI (`androidboot.selinux=permissive` in
  the stock Note 3 kernel command line).
