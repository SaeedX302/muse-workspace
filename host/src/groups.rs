//! Menjalankan satu putaran obrolan grup.

use crate::{
    agents,
    api::{now_ms, App, Failure, Outcome},
    engine::Engine,
};
use axum::http::StatusCode;
use muse_core::{
    group::{self, Turn},
    model::{Agent, Data, Group, GroupMessage, GroupMode, ReplyStatus},
    new_id,
};
use std::sync::Arc;

/// Pesan yang disimpan per grup; yang lebih lama dibuang.
const MAX_MESSAGES: usize = 200;

/// `(nama, jawaban)`
type Answer = (String, String);

/// Satu jawaban yang ditunggu.
#[derive(Clone)]
struct Seat {
    message_id: String,
    account_id: String,
    name: String,
}

struct Round {
    group_id: String,
    group_name: String,
    mode: GroupMode,
    /// Isi yang dikirim, termasuk instruksi skill.
    question: String,
    question_id: String,
    /// `(ID, nama)` semua anggota.
    names: Vec<(String, String)>,
    seats: Vec<Seat>,
    summary: Option<Seat>,
}

pub fn find<'a>(data: &'a mut Data, id: &str) -> Outcome<&'a mut Group> {
    data.groups.iter_mut().find(|g| g.id == id).ok_or_else(Failure::not_found)
}

/// Menyimpan pertanyaan beserta tempat jawabannya, lalu menjalankan putaran di latar belakang.
/// `to` berisi anggota yang diminta menjawab; kosong berarti semua.
pub fn start<E: Engine>(
    app: &Arc<App<E>>,
    group_id: &str,
    shown: &str,
    question: String,
    to: Vec<String>,
) -> Outcome<()> {
    let mut running = app.running.lock().unwrap();
    if running.get(group_id).is_some_and(|task| !task.is_finished()) {
        return Err(Failure::new(StatusCode::CONFLICT, "grup_masih_menjawab"));
    }
    let round = app.update(|d| {
        let mut names: Vec<_> = d.accounts.iter().map(|a| (a.id.clone(), a.alias.clone())).collect();
        names.extend(d.agents.iter().map(|a| (a.id.clone(), a.name.clone())));
        let g = find(d, group_id)?;
        if to.iter().any(|id| !g.members.contains(id)) {
            return Err(Failure::bad("bukan_anggota"));
        }
        names.retain(|(id, _)| g.members.contains(id));
        let question_id = new_id();
        g.messages.push(GroupMessage {
            id: question_id.clone(),
            name: "Anda".into(),
            text: shown.into(),
            status: ReplyStatus::Done,
            to: to.clone(),
            created_at_ms: now_ms(),
            ..Default::default()
        });
        let mut seat = |account_id: &String, summary: bool| {
            let name = names.iter().find(|(id, _)| id == account_id)?.1.clone();
            let message = GroupMessage {
                id: new_id(),
                account_id: Some(account_id.clone()),
                name: name.clone(),
                summary,
                created_at_ms: now_ms(),
                ..Default::default()
            };
            let seat = Seat { message_id: message.id.clone(), account_id: account_id.clone(), name };
            g.messages.push(message);
            Some(seat)
        };
        let seats: Vec<_> = g
            .members
            .iter()
            .filter(|id| to.is_empty() || to.contains(id))
            .filter_map(|id| seat(id, false))
            .collect();
        if seats.len() < if to.is_empty() { 2 } else { 1 } {
            return Err(Failure::bad("anggota_kurang"));
        }
        let summary = match g.mode {
            GroupMode::Review if seats.len() > 1 => seat(&seats[0].account_id, true),
            _ => None,
        };
        let extra = g.messages.len().saturating_sub(MAX_MESSAGES);
        g.messages.drain(..extra);
        Ok(Round {
            group_id: g.id.clone(),
            group_name: g.name.clone(),
            mode: g.mode,
            question,
            question_id,
            seats,
            summary,
            names,
        })
    })?;
    let task = tokio::spawn(run(app.clone(), round));
    running.insert(group_id.into(), task.abort_handle());
    Ok(())
}

/// Muse tetap menyelesaikan jawabannya sendiri; yang dihentikan hanya penantian dan langkah berikutnya.
pub fn stop<E: Engine>(app: &App<E>, group_id: &str) -> Outcome<()> {
    if let Some(task) = app.running.lock().unwrap().remove(group_id) {
        task.abort();
    }
    app.update(|d| {
        close_unfinished(find(d, group_id)?, "dihentikan");
        Ok(())
    })
}

pub fn close_unfinished(group: &mut Group, reason: &str) {
    for m in &mut group.messages {
        if matches!(m.status, ReplyStatus::Waiting | ReplyStatus::Answering) {
            m.status = ReplyStatus::Failed;
            m.error = Some(reason.into());
        }
    }
}

async fn run<E: Engine>(app: Arc<App<E>>, round: Round) {
    let mut answers: Vec<Answer> = Vec::new();
    if round.mode == GroupMode::Relay {
        for seat in &round.seats {
            answers.extend(ask(&app, &round, seat, Some(group::RELAY)).await);
        }
    } else {
        let all = round.seats.iter().map(|seat| ask(&app, &round, seat, None));
        answers.extend(futures_util::future::join_all(all).await.into_iter().flatten());
    }
    if let Some(chair) = &round.summary {
        if answers.len() > 1 {
            answers.extend(ask(&app, &round, chair, Some(group::REVIEW)).await);
        } else {
            set(&app, &round.group_id, &chair.message_id, ReplyStatus::Failed, Some("kurang_jawaban".into()));
        }
    }
    let body = match answers.last() {
        Some((name, text)) => format!("{name}: {text}"),
        None => "Tidak ada anggota yang berhasil menjawab.".into(),
    };
    app.group_finished(&round.group_id, &round.group_name, &body);
}

fn set<E: Engine>(
    app: &App<E>,
    group_id: &str,
    message_id: &str,
    status: ReplyStatus,
    error: Option<String>,
) {
    // Grup atau pesannya bisa sudah dihapus selama menunggu.
    let _ = app.update(|d| {
        if let Some(m) = find(d, group_id)?.messages.iter_mut().find(|m| m.id == message_id) {
            m.status = status;
            m.error = error;
        }
        Ok(())
    });
}

/// Disusun saat giliran tiba, agar memuat jawaban yang baru selesai.
fn turn<E: Engine>(app: &App<E>, round: &Round, seat: &Seat, follow: Option<&str>) -> Option<Turn> {
    let g = app.update(|d| find(d, &round.group_id).cloned()).ok()?;
    group::turn(&g, &seat.account_id, &round.question_id, &round.question, &round.names, follow)
}

/// Pesan baru dianggap diterima setelah dijawab. Bila gagal, pesannya dikirim lagi di giliran berikutnya.
fn answered<E: Engine>(app: &App<E>, round: &Round, seat: &Seat, turn: &Turn, text: String) -> Answer {
    let _ = app.update(|d| {
        for m in &mut find(d, &round.group_id)?.messages {
            if turn.seen.contains(&m.id) && !m.seen_by.contains(&seat.account_id) {
                m.seen_by.push(seat.account_id.clone());
            }
            if m.id == seat.message_id {
                m.status = ReplyStatus::Done;
                m.text = text.clone();
            }
        }
        Ok(())
    });
    (seat.name.clone(), text)
}

async fn ask<E: Engine>(app: &App<E>, round: &Round, seat: &Seat, follow: Option<&str>) -> Option<Answer> {
    let (group_id, message_id) = (&round.group_id, &seat.message_id);
    if let Some(agent) = app.agent(&seat.account_id) {
        return ask_agent(app, round, seat, &agent, follow).await;
    }
    let _turn = app.group_turns.acquire().await.ok()?;
    set(app, group_id, message_id, ReplyStatus::Answering, None);
    let turn = turn(app, round, seat, follow)?;
    let result = app.engine.ask(&seat.account_id, group_id, &turn.text, &turn.fresh).await;
    match app.note_login(&seat.account_id, result) {
        Ok(answer) => Some(answered(app, round, seat, &turn, answer)),
        Err(failure) => {
            set(app, group_id, message_id, ReplyStatus::Failed, Some(failure.1));
            None
        }
    }
}

/// Anggota selain Muse tidak menyimpan obrolan, jadi riwayat grup selalu disertakan.
async fn ask_agent<E: Engine>(
    app: &App<E>,
    round: &Round,
    seat: &Seat,
    agent: &Agent,
    follow: Option<&str>,
) -> Option<Answer> {
    let (group_id, message_id) = (&round.group_id, &seat.message_id);
    set(app, group_id, message_id, ReplyStatus::Answering, None);
    let turn = turn(app, round, seat, follow)?;
    match agents::ask(agent, &app.agent_dir(), &turn.fresh).await {
        Ok(answer) => Some(answered(app, round, seat, &turn, answer)),
        Err(code) => {
            set(app, group_id, message_id, ReplyStatus::Failed, Some(code));
            None
        }
    }
}
