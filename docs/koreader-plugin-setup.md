# KOReader setup on the Note 3 (2026-12-27)

KOReader `v2026.07.1` (`org.koreader.launcher`) with ZenOS plugin `4.4.2`.
User data lives on `/sdcard/koreader/`.

## Installed user plugins (`/sdcard/koreader/plugins/`)

- `ink-away.koplugin` v4.8.0 — handwriting notebooks, book ink annotation,
  layers/boards, PDF/PNG export.
  Local patch: `patches/koreader/0002-ink-away-use-android-pen-types.patch`
  lets it enable palm rejection now that the stylus bridge below reports pen/eraser
  tool types on Android.
- `phrasedeck.koplugin` v1.3.0 — highlight phrases into SRS flashcards; TSV/Markdown export.
- `ankiviewer.koplugin` v1.4.0 — study Anki `.apkg` decks offline on device.
- `anki.koplugin` (Ajatt-Tools) — dictionary lookup -> Anki note (needs AnkiConnect on LAN).

Built-in plugins enabled/used: Vocabulary builder (`vocabulary_builder.enabled=true`,
`with_context=true`), Export highlights, Japanese support (needs JMdict), ZenOS.

## Dictionaries (`/sdcard/koreader/data/dict/`)

- `wordnet-eng-eng/` — WordNet 1.7 (136,970 entries), `lang=eng-eng`
- `gcide-eng-eng/` — GNU Collaborative International Dictionary of English (108,121), `lang=eng-eng`
- `jmdict-jpn-eng/` — JMdict Japanese-English (188,380), `lang=jpn-eng`
- `wikdict-eng-spa/` — English-Spanish (68,702), `lang=eng-spa`
- `wikdict-spa-eng/` — Spanish-English (22,129), `lang=spa-eng`

## KOReader Android stylus backport

KOReader v2026.07.1's Android input ignores MotionEvent tool types, so Ink Away
disables palm rejection on Android. `patches/koreader/0001-koreader-android-stylus-tool-types-backport.patch`
backports the upstream Android tool-type support into
`/data/user/0/org.koreader.launcher/files/ffi/input_android.lua` (root) and marks
`package.loaded["ink_android_pen_types"] = true` for Ink Away's gate. Includes the
upstream historical-move sample support for smoother strokes. Re-apply after a
KOReader app update if its bundled `input_android.lua` is replaced.

KOReader Ink Away setting `inkaway_palm_reject=true` is set in
`/sdcard/koreader/settings.reader.lua`. Also note the ZenOS incompatible-plugin
check reports no conflicts with these plugins.
