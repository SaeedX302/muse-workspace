use crate::{
    model::{Account, Prompt, Skill},
    random,
};
use aes_gcm::{aead::Aead, Aes256Gcm, KeyInit, Nonce};
use argon2::{Algorithm, Argon2, Params, Version};
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

pub const MIN_PASSPHRASE: usize = 12;

// Susunan file: MAGIC, salt 16 byte, nonce 12 byte, ciphertext.
const MAGIC: &[u8; 5] = b"MWB1\n";
const SALT_END: usize = MAGIC.len() + 16;
const NONCE_END: usize = SALT_END + 12;

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
pub struct SavedCookie {
    pub name: String,
    pub value: String,
    pub domain: String,
    pub path: String,
    pub secure: bool,
    pub http_only: bool,
    /// Detik Unix; `None` untuk cookie sesi.
    pub expires: Option<i64>,
}

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
pub struct Backup {
    pub accounts: Vec<Account>,
    pub skills: Vec<Skill>,
    /// Tidak ada di backup lama.
    #[serde(default)]
    pub prompts: Vec<Prompt>,
    /// Kuncinya ID akun.
    pub cookies: BTreeMap<String, Vec<SavedCookie>>,
}

#[derive(Debug, PartialEq, thiserror::Error)]
pub enum BackupError {
    #[error("kata sandi minimal {MIN_PASSPHRASE} karakter")]
    ShortPassphrase,
    #[error("bukan file backup muse-workspace")]
    BadFormat,
    #[error("kata sandi salah atau file rusak")]
    WrongPassphrase,
}

pub fn seal(backup: &Backup, pass: &str) -> Result<Vec<u8>, BackupError> {
    if pass.chars().count() < MIN_PASSPHRASE {
        return Err(BackupError::ShortPassphrase);
    }
    let (salt, nonce) = (random::<16>(), random::<12>());
    let plain = serde_json::to_vec(backup).expect("backup selalu bisa ditulis sebagai JSON");
    let sealed = cipher(pass, &salt)
        .encrypt(Nonce::from_slice(&nonce), plain.as_slice())
        .expect("backup jauh di bawah batas AES-GCM");
    Ok([MAGIC.as_slice(), &salt, &nonce, &sealed].concat())
}

/// Argon2id 64 MiB, 3 iterasi, 1 jalur.
fn cipher(pass: &str, salt: &[u8]) -> Aes256Gcm {
    let params = Params::new(64 * 1024, 3, 1, Some(32)).expect("parameter Argon2 tetap dan sah");
    let mut key = [0u8; 32];
    Argon2::new(Algorithm::Argon2id, Version::V0x13, params)
        .hash_password_into(pass.as_bytes(), salt, &mut key)
        .expect("panjang salt dan kunci tetap dan sah");
    Aes256Gcm::new(&key.into())
}

pub fn open(bytes: &[u8], pass: &str) -> Result<Backup, BackupError> {
    if !bytes.starts_with(MAGIC) || bytes.len() < NONCE_END {
        return Err(BackupError::BadFormat);
    }
    let plain = cipher(pass, &bytes[MAGIC.len()..SALT_END])
        .decrypt(Nonce::from_slice(&bytes[SALT_END..NONCE_END]), &bytes[NONCE_END..])
        .map_err(|_| BackupError::WrongPassphrase)?;
    serde_json::from_slice(&plain).map_err(|_| BackupError::BadFormat)
}

#[cfg(test)]
mod tests {
    use super::*;

    const PASS: &str = "kata sandi panjang";

    fn sample() -> Backup {
        let cookie = SavedCookie { name: "sid".into(), value: "rahasia-sekali".into(), ..Default::default() };
        Backup {
            accounts: vec![Account { id: "a".into(), ..Default::default() }],
            cookies: BTreeMap::from([("a".into(), vec![cookie])]),
            ..Default::default()
        }
    }

    #[test]
    fn round_trip() {
        let bytes = seal(&sample(), PASS).unwrap();
        assert!(!bytes.windows(14).any(|w| w == b"rahasia-sekali"));
        assert_eq!(open(&bytes, PASS).unwrap(), sample());
    }

    #[test]
    fn wrong_passphrase_errors() {
        let bytes = seal(&sample(), PASS).unwrap();
        assert_eq!(open(&bytes, "kata sandi lainnya"), Err(BackupError::WrongPassphrase));
    }

    #[test]
    fn tampered_byte_errors() {
        let bytes = seal(&sample(), PASS).unwrap();
        for i in [5, 21, bytes.len() - 1] {
            let mut bad = bytes.clone();
            bad[i] ^= 1;
            assert_eq!(open(&bad, PASS), Err(BackupError::WrongPassphrase));
        }
        assert_eq!(open(b"bukan backup", PASS), Err(BackupError::BadFormat));
        assert_eq!(open(&bytes[..20], PASS), Err(BackupError::BadFormat));
    }

    #[test]
    fn short_passphrase_errors() {
        assert_eq!(seal(&sample(), "pendek"), Err(BackupError::ShortPassphrase));
    }
}
