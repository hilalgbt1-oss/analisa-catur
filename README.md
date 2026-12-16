# Catur Float

Overlay mengambang untuk analisa catur di atas aplikasi lain (TikTok, browser, chess app).
Memakai Stockfish 16 (MultiPV 3). Panah: 🟢 bagus, 🟡 lumayan, 🔴 kurang bagus.

## Build di GitHub
1. Buat repo baru, upload seluruh isi folder ini (pastikan folder `.github/workflows/build.yml` ikut).
2. Tab **Actions** → **Build APK** → **Run workflow** (atau otomatis saat push ke `main`).
3. Setelah hijau, buka run-nya → **Artifacts** → unduh `CaturFloat-apk` → install `app-debug.apk`.
Hanya HP arm64 (hampir semua HP Android modern).

## Cara pakai
1. Buka app, beri izin overlay + rekam layar (pilih seluruh layar).
2. Buka papan catur, tekan bubble kuda.
3. Pilih **▶ Mulai analisa** (otomatis, scan tiap ada perubahan) atau **👆 Analisa tap**.

Panah: 1 hijau (terbaik), 2 kuning, 3 merah.
Kalau deteksi meleset: **📐 Atur manual**. Kalau warna/giliran salah: tombol **Bawah** / **Giliran**.

## Batasan
- Pengenalan bidak memakai model kecil yang dilatih dari bidak 2D gaya umum; bidak 3D atau tema sangat unik bisa salah baca.
- Mode portrait. En passant tidak dideteksi.

## Tampilan float
Menu float punya halaman **Tampilan float** (ikon palet): pilih warna hint — Auto (hijau/kuning/merah menurut kualitas), Hijau, Kuning, Biru, Pink, Ungu, Oranye, atau Rainbow. Pilihan tersimpan.

## Bot Geometry Dash
Menu > **Bot Geometry Dash**: nyalakan bot, buka level Geometry Dash (mode kotak/cube), bot mengetuk layar sendiri saat ada rintangan gelap di depan pemain. Sesuaikan posisi pemain, garis tanah, jarak antisipasi, kepekaan, dan jeda lompat lewat slider (ada tampilan zona deteksi untuk kalibrasi). Bot hanya bereaksi saat Geometry Dash terbuka. Butuh layanan Aksesibilitas aktif.

## Inti Rust (cepat, ringan, responsif)
Semua logika berat ada di Rust (`native/`, dimuat lewat JNI sebagai `libcaturfast.so`):
- deteksi papan dan pengenalan bidak (CNN), memakai beberapa inti CPU;
- aturan catur: langkah sah, pembetulan salah baca 1 petak, FEN, skak, rokade (`chess.rs`);
- konversi piksel layar ke abu-abu tanpa Bitmap;
- analisis zona rintangan bot Geometry Dash.
Java/Kotlin hanya tersisa untuk hal yang wajib lewat API Android (overlay, rekam layar, layanan Aksesibilitas, UI) dan menjalankan proses Stockfish.
Uji: `cd native && cargo test --release`.

## Ukuran APK
Memakai Stockfish 16 (jaringan NNUE ~40 MB) alih-alih 17 (~80 MB), sehingga APK turun dari sekitar 60 MB ke sekitar 40 MB. Workflow gagal otomatis bila APK >= 60 MB.
