//! Memutuskan kapan perubahan di halaman Muse layak diberitahukan.

#[derive(Debug, Clone, PartialEq)]
pub struct Line {
    pub id: String,
    pub mine: bool,
    pub text: String,
}

#[derive(Debug, Clone, PartialEq)]
pub enum Alert {
    Replied(String),
    NeedsApproval,
}

/// Catatan terakhir tentang satu akun.
#[derive(Debug, Default)]
pub struct Watch {
    started: bool,
    approval: bool,
    /// Balasan Muse terakhir yang sudah diketahui.
    last: Option<String>,
    /// Balasan baru yang menunggu dipastikan tidak bersambung.
    candidate: Option<String>,
}

impl Watch {
    pub fn step(&mut self, working: bool, approval: bool, lines: &[Line]) -> Option<Alert> {
        let reply = lines.iter().rev().find(|l| !l.mine);
        let asked = !std::mem::replace(&mut self.approval, approval) && approval;
        // Berpindah obrolan bukan balasan baru: pesan lama yang dikenal tidak ada lagi di layar.
        let same_chat = match &self.last {
            Some(id) => lines.iter().any(|l| l.id == *id),
            None => lines.len() <= 3,
        };
        if !std::mem::replace(&mut self.started, true) || !same_chat {
            self.last = reply.map(|l| l.id.clone());
            self.candidate = None;
            return None;
        }
        if asked {
            return Some(Alert::NeedsApproval);
        }
        let reply = reply.filter(|l| !working && self.last.as_ref() != Some(&l.id));
        let Some(reply) = reply else {
            self.candidate = None;
            return None;
        };
        if self.candidate.as_ref() != Some(&reply.id) {
            self.candidate = Some(reply.id.clone());
            return None;
        }
        self.last = self.candidate.take();
        Some(Alert::Replied(reply.text.clone()))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn chat(ids: &[&str]) -> Vec<Line> {
        ids.iter()
            .map(|id| Line { id: (*id).into(), mine: id.starts_with('u'), text: format!("isi {id}") })
            .collect()
    }

    fn started(ids: &[&str]) -> Watch {
        let mut w = Watch::default();
        assert_eq!(w.step(false, false, &chat(ids)), None);
        w
    }

    #[test]
    fn old_messages_are_silent() {
        let mut w = started(&["u1", "m1"]);
        assert_eq!(w.step(false, false, &chat(&["u1", "m1"])), None);
    }

    #[test]
    fn finished_reply_alerts_once() {
        let mut w = started(&["u1", "m1"]);
        assert_eq!(w.step(true, false, &chat(&["u1", "m1", "u2"])), None);
        assert_eq!(w.step(true, false, &chat(&["u1", "m1", "u2", "m2"])), None);
        assert_eq!(w.step(false, false, &chat(&["u1", "m1", "u2", "m2"])), None);
        assert_eq!(
            w.step(false, false, &chat(&["u1", "m1", "u2", "m2"])),
            Some(Alert::Replied("isi m2".into()))
        );
        assert_eq!(w.step(false, false, &chat(&["u1", "m1", "u2", "m2"])), None);
    }

    #[test]
    fn several_bubbles_alert_once() {
        let mut w = started(&["m1"]);
        assert_eq!(w.step(false, false, &chat(&["m1", "m2"])), None);
        assert_eq!(w.step(false, false, &chat(&["m1", "m2", "m3"])), None);
        assert_eq!(w.step(false, false, &chat(&["m1", "m2", "m3"])), Some(Alert::Replied("isi m3".into())));
    }

    #[test]
    fn switching_chat_is_silent() {
        let mut w = started(&["u1", "m1"]);
        for _ in 0..3 {
            assert_eq!(w.step(false, false, &chat(&["u8", "m8", "u9", "m9"])), None);
        }
    }

    #[test]
    fn first_reply_in_new_chat_alerts() {
        let mut w = started(&[]);
        assert_eq!(w.step(true, false, &chat(&["u1"])), None);
        assert_eq!(w.step(false, false, &chat(&["u1", "m1"])), None);
        assert_eq!(w.step(false, false, &chat(&["u1", "m1"])), Some(Alert::Replied("isi m1".into())));
    }

    #[test]
    fn approval_alerts_once_per_request() {
        let mut w = started(&["m1"]);
        assert_eq!(w.step(true, true, &chat(&["m1"])), Some(Alert::NeedsApproval));
        assert_eq!(w.step(true, true, &chat(&["m1"])), None);
        assert_eq!(w.step(true, false, &chat(&["m1"])), None);
        assert_eq!(w.step(true, true, &chat(&["m1"])), Some(Alert::NeedsApproval));
    }
}
