# Domain & Architecture Glossary — Open Draw Music

Istilah kanonis untuk domain dan arsitektur modul pada `opendrawmusic-rebuild`:

- **Project (`MusicProject`)**: Dokumen komposisi musik lengkap beserta pengaturan global (`bpm`, `rootMidi`, `scale`, `steps`, `rows`, `selectedTool`, `selectedInstrument`) dan daftar berurutan **Frame**.
- **Frame (`ProjectFrame`)**: Satu halaman/bar grid pada timeline (`1..N`), berisi daftar **Layer** berurutan dan indeks layer aktif (`activeLayerIndex`).
- **Layer (`ProjectLayer`)**: Lapisan instrumen independen di dalam sebuah **Frame**, memiliki `id` unik, `name`, `instrument`, `visible`, serta daftar **Stroke**.
- **Stroke (`ProjectStroke`)**: Satu goresan gambar (`TRUE_FREE_DRAW` polyline atau `BRUSH` blok sel) pada sebuah **Layer**, menyimpan `instrument`, `tool`, `points` ternormalisasi kanvas absolut, dan `cells`.
- **ProjectSession**: Deep module pure-Kotlin yang menjadi pemilik tunggal state penyuntingan aktif (`MusicProject`, `FrameHistory`, `ClipboardPayload`, `selectedRow`) di belakang satu interface command + `ProjectSessionState` + `SessionEffect`.
- **FrameHistory**: Struktur internal undo/redo per `(frameIndex, layerId)` yang dikelola penuh di dalam `ProjectSession`.
- **ClipboardPayload**: Payload salinan in-memory (`Frame` atau `Layer`) dengan deep-clone terisolasi.
- **SessionEffect**: Efek diskrit yang dihasilkan oleh `ProjectSession` untuk diadaptasi oleh caller UI/Audio (`SyncPlaybackBpm`, `JumpPlaybackFrame`, `RestartPlayback`, `ToastNotice`).
