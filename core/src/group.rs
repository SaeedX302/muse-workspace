//! Susunan pesan untuk obrolan grup.

use crate::model::{GroupMessage, ReplyStatus};

const HISTORY_CHARS: usize = 8000;
const ANSWER_CHARS: usize = 6000;

/// `(nama, jawaban)`
pub type Answer = (String, String);

/// Bagian akhir teks, dipotong pada batas karakter.
fn tail(text: &str, max: usize) -> String {
    let skip = text.chars().count().saturating_sub(max);
    text.chars().skip(skip).collect()
}

fn head(text: &str, max: usize) -> String {
    match text.char_indices().nth(max) {
        Some((end, _)) => format!("{}… (dipotong)", &text[..end]),
        None => text.to_string(),
    }
}

fn list(answers: &[Answer]) -> String {
    answers
        .iter()
        .map(|(name, text)| format!("### {name}\n{}", head(text, ANSWER_CHARS)))
        .collect::<Vec<_>>()
        .join("\n\n")
}

/// Riwayat grup untuk anggota yang memulai obrolan sampingan baru.
pub fn history(messages: &[GroupMessage]) -> String {
    let lines: Vec<_> = messages
        .iter()
        .filter(|m| m.status == ReplyStatus::Done && !m.text.is_empty())
        .map(|m| format!("{}: {}", m.name, m.text))
        .collect();
    tail(&lines.join("\n\n"), HISTORY_CHARS)
}

pub fn with_history(history: &str, text: &str) -> String {
    if history.is_empty() {
        return text.to_string();
    }
    format!("Riwayat obrolan grup:\n\n{history}\n\n---\n\nPesan baru:\n\n{text}")
}

/// Estafet: tiap anggota melanjutkan jawaban sebelumnya.
pub fn relay(question: &str, answers: &[Answer]) -> String {
    if answers.is_empty() {
        return question.to_string();
    }
    format!(
        "{question}\n\n---\n\nJawaban anggota sebelumnya:\n\n{}\n\n---\n\nGiliran Anda: kerjakan pesan di atas dengan melanjutkan jawaban terakhir, perbaiki bila ada yang salah, lalu tulis hasil lengkapnya.",
        list(answers)
    )
}

/// Tinjau: satu anggota memeriksa semua jawaban dan menyimpulkan.
pub fn review(question: &str, answers: &[Answer]) -> String {
    format!(
        "{question}\n\n---\n\nJawaban tiap anggota:\n\n{}\n\n---\n\nPeriksa kesalahan dan pertentangan di antara jawaban di atas, lalu tulis satu jawaban akhir.",
        list(answers)
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    fn message(name: &str, text: &str, status: ReplyStatus) -> GroupMessage {
        GroupMessage { name: name.into(), text: text.into(), status, ..Default::default() }
    }

    #[test]
    fn history_skips_unfinished_and_keeps_the_end() {
        let list = [
            message("Anda", "awal", ReplyStatus::Done),
            message("Kerja", "", ReplyStatus::Failed),
            message("Riset", "belum", ReplyStatus::Answering),
            message("Kerja", "jawab", ReplyStatus::Done),
        ];
        assert_eq!(history(&list), "Anda: awal\n\nKerja: jawab");
        let long = [message("Anda", &("😀".repeat(9000) + "akhir"), ReplyStatus::Done)];
        assert_eq!(history(&long).chars().count(), 8000);
        assert!(history(&long).ends_with("akhir"));
    }

    #[test]
    fn no_history_leaves_text_alone() {
        assert_eq!(with_history("", "halo"), "halo");
        assert!(with_history("Anda: hai", "halo").ends_with("halo"));
    }

    #[test]
    fn relay_passes_earlier_answers() {
        assert_eq!(relay("Tanya?", &[]), "Tanya?");
        let text = relay("Tanya?", &[("Kerja".into(), "empat".into())]);
        assert!(text.starts_with("Tanya?") && text.contains("### Kerja\nempat"));
    }

    #[test]
    fn review_has_every_answer_and_bounds_each() {
        let text = review("Tanya?", &[("A".into(), "satu".into()), ("B".into(), "é".repeat(7000))]);
        assert!(text.contains("### A\nsatu") && text.contains("… (dipotong)"));
        assert!(text.chars().count() < 6500);
    }
}
