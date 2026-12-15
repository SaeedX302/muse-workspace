use crate::model::Data;
use std::{
    fs::{self, File},
    io::{self, Write},
    path::Path,
};

#[derive(Debug, thiserror::Error)]
pub enum StoreError {
    #[error("gagal membaca atau menulis data: {0}")]
    Io(#[from] io::Error),
    #[error("file data rusak: {0}")]
    Corrupt(#[from] serde_json::Error),
}

pub fn load(path: &Path) -> Result<Data, StoreError> {
    match fs::read(path) {
        Ok(bytes) => Ok(serde_json::from_slice(&bytes)?),
        Err(e) if e.kind() == io::ErrorKind::NotFound => Ok(Data::default()),
        Err(e) => Err(e.into()),
    }
}

pub fn save(path: &Path, data: &Data) -> Result<(), StoreError> {
    let tmp = path.with_extension("json.tmp");
    let mut file = File::create(&tmp)?;
    file.write_all(&serde_json::to_vec_pretty(data)?)?;
    file.sync_all()?;
    drop(file);
    fs::rename(&tmp, path)?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::model::Account;

    fn sample() -> Data {
        Data {
            accounts: vec![Account { id: "a".into(), alias: "Kerja".into(), ..Default::default() }],
            ..Default::default()
        }
    }

    #[test]
    fn missing_file_is_empty() {
        let dir = tempfile::tempdir().unwrap();
        assert_eq!(load(&dir.path().join("data.json")).unwrap(), Data::default());
    }

    #[test]
    fn round_trip() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("data.json");
        save(&path, &Data::default()).unwrap();
        save(&path, &sample()).unwrap();
        assert_eq!(load(&path).unwrap(), sample());
    }

    #[test]
    fn corrupt_file_errors_and_is_kept() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("data.json");
        fs::write(&path, "{rusak").unwrap();
        assert!(matches!(load(&path), Err(StoreError::Corrupt(_))));
        assert_eq!(fs::read_to_string(&path).unwrap(), "{rusak");
    }

    #[test]
    fn leftover_temp_is_ignored() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("data.json");
        save(&path, &sample()).unwrap();
        fs::write(dir.path().join("data.json.tmp"), "{rusak").unwrap();
        assert_eq!(load(&path).unwrap(), sample());
        save(&path, &Data::default()).unwrap();
        assert_eq!(load(&path).unwrap(), Data::default());
    }
}
