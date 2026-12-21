# artSie

**artSie** is a high-fidelity, local Android music player built with **Kotlin**, **Jetpack Compose (Material 3)**, **Media3 ExoPlayer**, and **Room**, engineered for phones, Digital Audio Players (DAPs), foldables, tablets, and car head-units.

---

## Key Features

### 1. Music Sources & Library
- **Multi-Folder Local Hi-Res Scanner**: Indexes internal MediaStore audio and user-selected SAF folders (internal storage, SD cards, USB drives) for `FLAC`, `ALAC`, `WAV`, `AIFF`, `Opus`, `MP3`, `M4A`, and `WebM`.
- **YouTube Music / InnerTube Streaming & Add-On Servers**: Search streaming catalogs and optional third-party add-on servers with structured title/artist matching, plus curated lossless FLAC internet radio.
- **Playlist Link Importer**: Import links from Apple Music, Spotify, and YouTube Music into local synced playlists.
- **Library Power Tools**: Album Artists, Folders view with mount status, Hi-Res (24-bit+) filter, A–Z jump rail, accent-insensitive + filename search with inline Play/Shuffle, Invert Selection, Liked track reordering, Hide/Restore/Delete, and embedded Tag Editor.

### 2. Audiophile Playback Engine
- **Bit-Perfect Path Planning**: Live `Source → Decoder → DSP → Output` pipeline inspection with `Bit-Perfect`, `Original Quality`, and `Seamless FLAC` badges plus a live **Fidelity Score**.
- **USB DAC Support**: Detects attached USB Audio Class devices (up to 32-bit / 384 kHz), stores per-DAC volume memory with configurable safe volume caps, and inserts configurable lead-in silence on sample-rate switches.
- **Gapless + 3-Track Lossless Look-Ahead**: Pre-plans upcoming tracks and supports Seamless Quality Upgrade (lossy → FLAC).
- **Media3 MediaLibraryService**: Background playback surviving Doze, lock-screen & notification controls, Android Auto browse tree, pause on headphone unplug / phone call, and sleep timer.

### 3. Now Playing Skins
- **Modern (Default)**: Cover-driven ambient gradient with zero-flash crossfade, HLS music video toggle, and floating volume bar.
- **Vinyl**: 4 platter finishes (`Classic Wax`, `Amber Smoke`, `Gold Master`, `Cobalt Ice`), rotating grooves, landscape full/cropped disc option, and **headshell-only tonearm seeking**.
- **Poster**: 60 fps curved rim visualizer paired with word-by-word synced lyrics and multi-line upcoming preview.

### 4. Synced Lyrics & Auto-Romanization
- Enhanced word-level `.lrc` parser + sidecar `.lrc` lookup + **LRCLIB** multi-provider matching.
- Offline **Auto-Romanization** for Japanese, Korean, Cyrillic, Hindi, Arabic, Thai, and common CJK.
- Per-song lyrics offset, one-tap Auto-Sync with Undo, 4 animation styles, **Lyrics Share Cards**, and **Lyric Video** preview.

### 5. Downloads, Listen Together & Privacy
- **Template Downloads**: Save to public `Music/artSie`, custom SAF folders, or private hidden packages with `{album_artist}/{album}` and `{track_num} - {title}` tag chips, live preview, Album Artist tagging, and SD unmount safety.
- **Listen Together**: Manual queue sharing, room hosting/joining, and resilient queue recovery with Undo.
- **Local-First Privacy**: Zero ads, zero forced accounts, local JSON backups, and local-only diagnostic log export.
---

## License

Open-source friendly (GPL-3.0 style licensing).
