# Tampilan Muse Workspace

Program Windows menyajikan halaman yang sama untuk browser laptop dan HP yang dipasangkan. Daftar akun menyejajarkan sisa kuota agar mudah dibandingkan. Nama akun di kepala obrolan menunjukkan tujuan pesan, termasuk saat daftar akun disembunyikan.

## Susunan berkas

- `index.html` memuat kerangka halaman, navigasi, dan dialog.
- `js/core.js` berisi status aplikasi, permintaan API, dan fungsi antarmuka bersama. Berkas lain dipisah per fitur. `js/start.js` menjalankan aplikasi setelah semua fungsi tersedia.
- `css/base.css` mengatur warna, tipografi, dan kontrol bersama. `shell.css` mengatur navigasi laptop dan HP. Gaya setiap bagian ada di `accounts.css`, `chat.css`, dan `pages.css`.
- `fonts/` menyimpan Plus Jakarta Sans beserta lisensinya. Aplikasi tidak mengambil font dari internet.
- `sw.js` hanya menyimpan aset statis. Jangan simpan data akun, obrolan, atau respons API di cache ini.

## Mengubah tampilan

[Daftar aset](../host/src/assets.rs) menentukan urutan penggabungan JavaScript dan CSS saat kompilasi. Tambahkan berkas sumber baru di sana. Semua berkas JavaScript berbagi ruang lingkup dalam satu modul. Browser tetap meminta `/app.js` dan `/style.css`.

Tutup program dari ikon di dekat jam. Dari akar proyek, jalankan `cargo build` lalu `.\mulai.cmd`. Tidak perlu npm. Periksa tema terang dan gelap, navigasi papan ketik, serta tampilan di kedua sisi batas 860 piksel. Mode teks dirender di browser. Tampilan asli menerima siaran halaman Muse dari laptop.
