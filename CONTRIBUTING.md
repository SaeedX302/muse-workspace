# Panduan Kontribusi

Terima kasih sudah tertarik membantu muse-workspace.

## Sebelum mulai

- Cari issue yang sudah ada sebelum membuat yang baru.
- Untuk fitur atau perubahan besar, buka issue dulu agar arahnya disepakati.
- Laporkan celah keamanan lewat [SECURITY.md](SECURITY.md), bukan issue publik.

## Mengirim perubahan

1. Fork repo dan buat branch dari `main`.
2. Buat satu perubahan yang jelas per pull request.
3. Tambahkan uji untuk perilaku baru atau bug yang diperbaiki.
4. Setelah kode Rust tersedia, pastikan perintah ini berhasil:

   ```bash
   cargo fmt --all --check
   cargo clippy --workspace --all-targets -- -D warnings
   cargo test --workspace
   ```

5. Tulis commit dengan format [Conventional Commits](https://www.conventionalcommits.org), misalnya `fix: pertahankan kuota lama saat gagal dibaca`.

## Aturan proyek

- Jangan memasukkan cookie, token, kata sandi, atau data akun asli ke kode, uji, log, maupun tangkapan layar.
- Jangan menambahkan telemetri, persetujuan otomatis, atau rotasi akun otomatis.
- Jelaskan alasan setiap dependensi baru.
- Kode dari proyek lain harus berlisensi cocok dan mencantumkan sumbernya.

Kontribusi Anda dirilis dengan [Lisensi MIT](LICENSE).
