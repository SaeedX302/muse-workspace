//! Menjalankan satu putaran obrolan grup.

use crate::{
    agents,
    api::{now_ms, App, Failure, Outcome},
    engine::Engine,
};
use axum::http::StatusCode;
use muse_core::{
    group::{self, Answer},
    model::{Agent, Data, Group, GroupMessage, GroupMode, ReplyStatus},
    new_id,
};
use std::sync::Arc;

/// Pesan yang disimpan per grup; yang lebih lama dibuang.
const MAX_MESSAGES: usize = 200;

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
    question: String,
    history: String,
    seats: Vec<Seat>,
    summary: Option<Seat>,
}

pub fn find<'a>(data: &'a mut Data, id: &str) -> Outcome<&'a mut Group> {
    data.groups.iter_mut().find(|g| g.id == id).ok_or_else(Failure::not_found)
}

/// Menyimpan pertanyaan beserta tempat jawabannya, lalu menjalankan putaran di latar belakang.
pub fn start<E: Engine>(app: &Arc<App<E>>, group_id: &str, shown: &str, question: String) -> Outcome<()> {
    let mut running = app.running.lock().unwrap();
    if running.get(group_id).is_some_and(|task| !task.is_finished()) {
        return Err(Failure::new(StatusCode::CONFLICT, "grup_masih_menjawab"));
    }
    let round = app.update(|d| {
        let mut names: Vec<_> = d.accounts.iter().map(|a| (a.id.clone(), a.alias.clone())).collect();
        names.extend(d.agents.iter().map(|a| (a.id.clone(), a.name.clone())));
        let g = find(d, group_id)?;
        let history = group::history(&g.messages);
        g.messages.push(GroupMessage {
            id: new_id(),
            name: "Anda".into(),
            text: shown.into(),
            status: ReplyStatus::Done,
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
        let seats: Vec<_> = g.members.iter().filter_map(|id| seat(id, false)).collect();
        if seats.len() < 2 {
            return Err(Failure::bad("anggota_kurang"));
        }
        let summary = match g.mode {
            GroupMode::Review => seat(&seats[0].account_id, true),
            _ => None,
        };
        let extra = g.messages.len().saturating_sub(MAX_MESSAGES);
        g.messages.drain(..extra);
        Ok(Round {
            group_id: g.id.clone(),
            group_name: g.name.clone(),
            mode: g.mode,
            question,
            history,
            seats,
            summary,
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
            let text = group::relay(&round.question, &answers);
            answers.extend(ask(&app, &round, seat, &text).await);
        }
    } else {
        let all = round.seats.iter().map(|seat| ask(&app, &round, seat, &round.question));
        answers.extend(futures_util::future::join_all(all).await.into_iter().flatten());
    }
    if let Some(chair) = &round.summary {
        if answers.len() > 1 {
            answers.extend(ask(&app, &round, chair, &group::review(&round.question, &answers)).await);
        } else {
            set(&app, &round.group_id, &chair.message_id, ReplyStatus::Failed, Err("kurang_jawaban".into()));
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
    text: Result<String, String>,
) {
    // Grup atau pesannya bisa sudah dihapus selama menunggu.
    let _ = app.update(|d| {
        if let Some(m) = find(d, group_id)?.messages.iter_mut().find(|m| m.id == message_id) {
            m.status = status;
            match text {
                Ok(text) => m.text = text,
                Err(code) => m.error = Some(code),
            }
        }
        Ok(())
    });
}

async fn ask<E: Engine>(app: &App<E>, round: &Round, seat: &Seat, text: &str) -> Option<Answer> {
    let (group_id, message_id) = (&round.group_id, &seat.message_id);
    if let Some(agent) = app.agent(&seat.account_id) {
        return ask_agent(app, round, seat, &agent, text).await;
    }
    let _turn = app.group_turns.acquire().await.ok()?;
    set(app, group_id, message_id, ReplyStatus::Answering, Ok(String::new()));
    let fresh = group::with_history(&round.history, text);
    let result = app.engine.ask(&seat.account_id, group_id, text, &fresh).await;
    match app.note_login(&seat.account_id, result) {
        Ok(answer) => {
            set(app, group_id, message_id, ReplyStatus::Done, Ok(answer.clone()));
            Some((seat.name.clone(), answer))
        }
        Err(failure) => {
            set(app, group_id, message_id, ReplyStatus::Failed, Err(failure.1));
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
    text: &str,
) -> Option<Answer> {
    let (group_id, message_id) = (&round.group_id, &seat.message_id);
    set(app, group_id, message_id, ReplyStatus::Answering, Ok(String::new()));
    match agents::ask(agent, &app.agent_dir(), &group::with_history(&round.history, text)).await {
        Ok(answer) => {
            set(app, group_id, message_id, ReplyStatus::Done, Ok(answer.clone()));
            Some((seat.name.clone(), answer))
        }
        Err(code) => {
            set(app, group_id, message_id, ReplyStatus::Failed, Err(code));
            None
        }
    }
}
