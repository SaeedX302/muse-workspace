//! Logika inti muse-workspace, tanpa jendela atau jaringan.

pub mod alert;
pub mod auth;
pub mod backup;
pub mod group;
pub mod model;
pub mod quota;
pub mod skills;
pub mod store;

pub(crate) fn random<const N: usize>() -> [u8; N] {
    let mut bytes = [0u8; N];
    getrandom::fill(&mut bytes).expect("sumber acak sistem operasi tidak tersedia");
    bytes
}

pub(crate) fn hex(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

pub fn sha256_hex(bytes: &[u8]) -> String {
    use sha2::Digest;
    hex(&sha2::Sha256::digest(bytes))
}

pub fn new_id() -> String {
    hex(&random::<16>())
}
