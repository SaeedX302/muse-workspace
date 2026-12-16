# Kebijakan Keamanan

## Versi yang didukung

Perbaikan keamanan diterapkan pada branch `main` dan rilis berikutnya. Hanya [rilis terbaru](https://github.com/ncholis/muse-workspace/releases/latest) yang didukung.

## Melaporkan celah

**Jangan melaporkan celah keamanan lewat issue publik.**

Gunakan [laporan privat GitHub](https://github.com/ncholis/muse-workspace/security/advisories/new) dan sertakan:

- bagian atau versi yang terdampak;
- langkah untuk mengulangi masalah;
- dampak yang mungkin terjadi.

Jangan menyertakan cookie, token, kata sandi, atau file backup asli. Gunakan data contoh.

Proyek ini dikelola secara sukarela, jadi tidak ada jaminan waktu tanggapan. Mohon beri waktu untuk perbaikan sebelum mempublikasikan temuan.

## Cakupan

Termasuk:

- akses ke API tanpa perangkat yang dipasangkan;
- kebocoran cookie, token, atau isi backup;
- tercampurnya sesi antar akun;
- eksekusi skrip dari isi pesan.

Tidak termasuk:

- celah pada Muse, Tailscale, atau WebView2; laporkan ke pengelolanya;
- penyerang yang sudah menguasai akun Windows pengguna.
