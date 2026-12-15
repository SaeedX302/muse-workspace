//! Menyegel rahasia dengan akun Windows pengguna (DPAPI), sehingga tidak tersimpan sebagai teks biasa.

use base64::{engine::general_purpose::STANDARD, Engine as _};
use std::{ffi::c_void, ptr};

#[repr(C)]
struct Blob {
    len: u32,
    data: *mut u8,
}

type Transform = unsafe extern "system" fn(
    *const Blob,
    *const c_void,
    *const Blob,
    *const c_void,
    *const c_void,
    u32,
    *mut Blob,
) -> i32;

#[link(name = "crypt32")]
extern "system" {
    fn CryptProtectData(
        input: *const Blob,
        description: *const c_void,
        entropy: *const Blob,
        reserved: *const c_void,
        prompt: *const c_void,
        flags: u32,
        output: *mut Blob,
    ) -> i32;
    fn CryptUnprotectData(
        input: *const Blob,
        description: *const c_void,
        entropy: *const Blob,
        reserved: *const c_void,
        prompt: *const c_void,
        flags: u32,
        output: *mut Blob,
    ) -> i32;
}

#[link(name = "kernel32")]
extern "system" {
    fn LocalFree(memory: *mut c_void) -> *mut c_void;
}

const UI_FORBIDDEN: u32 = 1;

fn transform(function: Transform, input: &[u8]) -> Option<Vec<u8>> {
    let source = Blob { len: input.len().try_into().ok()?, data: input.as_ptr().cast_mut() };
    let mut out = Blob { len: 0, data: ptr::null_mut() };
    // SAFETY: `source` menunjuk data yang hidup selama panggilan dan hanya dibaca. Pada keberhasilan, Windows
    // mengisi `out` dengan memori sepanjang `len` yang disalin dulu, lalu dibebaskan dengan LocalFree.
    unsafe {
        if function(&source, ptr::null(), ptr::null(), ptr::null(), ptr::null(), UI_FORBIDDEN, &mut out) == 0
        {
            return None;
        }
        let bytes = std::slice::from_raw_parts(out.data, out.len as usize).to_vec();
        LocalFree(out.data.cast());
        Some(bytes)
    }
}

pub fn seal(text: &str) -> Option<String> {
    Some(STANDARD.encode(transform(CryptProtectData, text.as_bytes())?))
}

pub fn open(sealed: &str) -> Option<String> {
    String::from_utf8(transform(CryptUnprotectData, &STANDARD.decode(sealed).ok()?)?).ok()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn round_trip_hides_the_text() {
        let sealed = seal("sk-rahasia").unwrap();
        assert!(!sealed.contains("rahasia"));
        assert_eq!(open(&sealed).as_deref(), Some("sk-rahasia"));
        assert_eq!(open("bukan segel"), None);
        assert_eq!(open(&STANDARD.encode(b"rusak")), None);
    }
}
