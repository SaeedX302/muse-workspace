use crate::model::Skill;

#[derive(Debug, PartialEq, thiserror::Error)]
pub enum SkillError {
    #[error("SKILL.md harus diawali frontmatter di antara dua baris ---")]
    NoFrontmatter,
    #[error("SKILL.md tidak punya name")]
    NoName,
}

pub fn parse(text: &str) -> Result<Skill, SkillError> {
    let text = text.trim_start_matches('\u{feff}').replace("\r\n", "\n");
    let rest = text.strip_prefix("---\n").ok_or(SkillError::NoFrontmatter)?;
    let (head, body) = rest
        .split_once("\n---\n")
        .or_else(|| rest.strip_suffix("\n---").map(|head| (head, "")))
        .ok_or(SkillError::NoFrontmatter)?;
    let name = field(head, "name").filter(|n| !n.is_empty()).ok_or(SkillError::NoName)?;
    Ok(Skill {
        id: crate::new_id(),
        name,
        description: field(head, "description").unwrap_or_default(),
        content: body.trim().to_string(),
    })
}

// shortcut: hanya kunci teks tingkat atas, pakai parser YAML bila skill butuh kunci bersarang
fn field(head: &str, key: &str) -> Option<String> {
    let mut lines = head.lines();
    let value = lines.find_map(|l| l.strip_prefix(key)?.strip_prefix(':'))?.trim();
    if matches!(value, ">" | ">-" | ">+" | "|" | "|-" | "|+") {
        let block: Vec<_> =
            lines.take_while(|l| l.is_empty() || l.starts_with([' ', '\t'])).map(str::trim).collect();
        let separator = if value.starts_with('>') { " " } else { "\n" };
        return Some(block.join(separator).trim().to_string());
    }
    if value.starts_with('"') {
        if let Ok(text) = serde_json::from_str(value) {
            return Some(text);
        }
    }
    if let Some(inner) = value.strip_prefix('\'').and_then(|v| v.strip_suffix('\'')) {
        return Some(inner.replace("''", "'"));
    }
    Some(value.to_string())
}

pub fn to_markdown(skill: &Skill) -> String {
    // String JSON juga string YAML yang sah.
    let quote = |s: &str| serde_json::Value::from(s).to_string();
    format!(
        "---\nname: {}\ndescription: {}\n---\n\n{}\n",
        quote(&skill.name),
        quote(&skill.description),
        skill.content
    )
}

/// Menaruh isi skill di depan pesan.
pub fn compose(skill: Option<&Skill>, message: &str) -> String {
    match skill {
        Some(s) => format!("{}\n\n---\n\n{message}", s.content),
        None => message.to_string(),
    }
}

/// Ringkasan `(peran, teks)` terakhir untuk dibawa ke akun lain.
pub fn handoff(messages: &[(String, String)]) -> String {
    const INTRO: &str = "Lanjutkan percakapan ini dari akun lain:\n\n";
    if messages.is_empty() {
        return String::new();
    }
    let recent = &messages[messages.len().saturating_sub(12)..];
    let body = recent
        .iter()
        .map(|(role, text)| format!("{}: {text}", if role == "user" { "Saya" } else { "Muse" }))
        .collect::<Vec<_>>()
        .join("\n\n");
    let room = 8000 - INTRO.chars().count();
    let skip = body.chars().count().saturating_sub(room);
    INTRO.chars().chain(body.chars().skip(skip)).collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn skill(name: &str, description: &str, content: &str) -> Skill {
        Skill { id: "1".into(), name: name.into(), description: description.into(), content: content.into() }
    }

    #[test]
    fn skill_round_trip() {
        let s =
            skill("ringkas: \"cepat\"", "Baris: satu\nbaris 'dua' \\ #x", "# Judul\n\n---\n\nIsi: \"ok\"");
        let p = parse(&to_markdown(&s)).unwrap();
        assert_eq!((p.name, p.description, p.content), (s.name, s.description, s.content));
    }

    #[test]
    fn plain_and_single_quoted_values() {
        let p = parse(
            "---\r\nname: tulis ulang\r\ndescription: 'it''s: ok'\r\nlicense: MIT\r\n---\r\n\r\nIsi\r\n",
        )
        .unwrap();
        assert_eq!(
            (p.name.as_str(), p.description.as_str(), p.content.as_str()),
            ("tulis ulang", "it's: ok", "Isi")
        );
    }

    #[test]
    fn folded_description() {
        let p = parse("---\nname: a\ndescription: >-\n  satu\n  dua\nversion: 1\n---\nIsi").unwrap();
        assert_eq!(p.description, "satu dua");
    }

    #[test]
    fn nested_keys_are_not_the_name() {
        assert_eq!(parse("---\nmetadata:\n  name: salah\n---\nIsi"), Err(SkillError::NoName));
    }

    #[test]
    fn skill_without_name_errors() {
        assert_eq!(parse("---\ndescription: x\n---\nIsi"), Err(SkillError::NoName));
        assert_eq!(parse("Isi saja"), Err(SkillError::NoFrontmatter));
        assert_eq!(parse("---\nname: x\nIsi"), Err(SkillError::NoFrontmatter));
    }

    #[test]
    fn compose_puts_skill_first() {
        let s = skill("a", "", "Jawab singkat.");
        assert_eq!(compose(Some(&s), "Halo"), "Jawab singkat.\n\n---\n\nHalo");
        assert_eq!(compose(None, "Halo"), "Halo");
    }

    #[test]
    fn handoff_keeps_last_12_messages_and_8000_chars() {
        let msgs: Vec<_> = (0..20).map(|i| ("user".to_string(), format!("pesan-{i}."))).collect();
        let out = handoff(&msgs);
        assert!(!out.contains("pesan-7."));
        assert!(out.contains("pesan-8.") && out.contains("pesan-19."));

        let long =
            vec![("user".to_string(), "awal".into()), ("assistant".to_string(), "😀".repeat(9000) + "akhir")];
        let out = handoff(&long);
        assert!(out.chars().count() <= 8000);
        assert!(out.ends_with("akhir") && !out.contains("awal"));
    }

    #[test]
    fn handoff_of_nothing_is_empty() {
        assert_eq!(handoff(&[]), "");
    }
}
