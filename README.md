# Catur Float

Overlay mengambang untuk analisa catur di atas aplikasi lain (TikTok, browser, chess app).
Memakai Stockfish 17 (MultiPV 3). Panah: 🟢 bagus, 🟡 lumayan, 🔴 kurang bagus.

## Build di GitHub
1. Buat repo baru, upload seluruh isi folder ini (pastikan folder `.github/workflows/build.yml` ikut).
2. Tab **Actions** → **Build APK** → **Run workflow** (atau otomatis saat push ke `main`).
3. Setelah hijau, buka run-nya → **Artifacts** → unduh `CaturFloat-apk` → install `app-debug.apk`.
Hanya HP arm64 (hampir semua HP Android modern).

## Cara pakai
1. Buka app, beri izin overlay + rekam layar.
2. Buka papan catur (video/app) di **posisi awal**, tekan bubble ♞.
3. **📐 Atur papan**: tarik 4 titik ke sudut papan (kiri-atas, kanan-atas, kanan-bawah, kiri-bawah) → SIMPAN.
4. Atur "Putih/Hitam di bawah" sesuai tampilan, lalu **🎓 Pelajari bidak**.
5. Buka video/papan sampai posisi yang mau dianalisa, tekan **▶ Mulai analisa**.

## Batasan
- Pengenalan bidak memakai template dari posisi awal; ganti tema/video → ulangi Pelajari.
- Panah disembunyikan sesaat (±0,2 dtk) saat capture, jadi ada kedipan kecil.
- Mode portrait saja. Castling/en passant tidak dideteksi.
