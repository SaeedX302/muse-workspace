// --- Tugas terjadwal ---

function renderTasks() {
  const total = state.accounts.reduce((n, a) => n + (a.tasks?.items.filter((t) => !t.paused).length ?? 0), 0);
  $('task-count').hidden = !total;
  $('task-count').textContent = total;
  $('open-tasks').title = total ? `Tugas terjadwal · ${total} aktif` : 'Tugas terjadwal';
  const list = state.accounts.filter((a) => a.logged_in || a.tasks);
  $('tasks').replaceChildren(...(list.length ? list.flatMap((a) => [
    h('h3', { textContent: a.alias }),
    h('p', { className: 'meta', textContent: readingTasks.has(a.id) ? 'Membaca…' : taskErrors[a.id] ?? (a.tasks ? `Dibaca ${ago(a.tasks.updated_at_ms)}` : 'Belum dibaca') }),
    a.tasks?.items.length ? h('ul', {}, ...a.tasks.items.map((t) => h('li', {},
      h('div', {}, h('b', { textContent: t.title }), h('p', { textContent: t.paused ? 'Dijeda' : [t.next, t.repeat].filter(Boolean).join(' · ') })),
      h('button', { textContent: 'Buka akun', onclick: () => { select(a.id, false); go('chat'); } }))))
      : a.tasks ? h('p', { className: 'blank', textContent: 'Tidak ada tugas terjadwal.' }) : '',
  ]) : [h('p', { className: 'blank', textContent: 'Belum ada akun yang login.' })]));
  $('refresh-tasks').disabled = readingTasks.size > 0 || !list.length;
}
const readingTasks = new Set();
const taskErrors = {};
async function refreshTasks(accounts) {
  if (readingTasks.size) return;
  for (const a of accounts) readingTasks.add(a.id);
  for (const a of accounts) {
    renderTasks();
    delete taskErrors[a.id];
    try {
      put(await api('POST', `/accounts/${a.id}/tasks`));
    } catch (e) {
      taskErrors[a.id] = `${message(e)}${a.tasks ? ` Daftar ini dari ${ago(a.tasks.updated_at_ms)}.` : ''}`;
    }
    readingTasks.delete(a.id);
  }
  renderTasks();
}
$('refresh-tasks').onclick = () => refreshTasks(state.accounts.filter((a) => a.logged_in));
$('open-tasks').onclick = () => {
  go('tugas');
  refreshTasks(state.accounts.filter((a) => a.logged_in && Date.now() - (a.tasks?.updated_at_ms ?? 0) > STALE_MS));
};
