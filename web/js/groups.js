// --- Grup ---

const MODES = {
  parallel: ['Serentak', 'Semua anggota menjawab sendiri-sendiri.'],
  review: ['Tinjau', 'Semua menjawab, lalu anggota pertama menyimpulkan.'],
  relay: ['Estafet', 'Bergiliran, masing-masing memperbaiki jawaban sebelumnya.'],
};
let groupId = null;
let groupTimer;
let groupShown = '';
let groupRun = 0;
const group = () => state.groups.find((g) => g.id === groupId);
const alias = (id) => state.accounts.find((a) => a.id === id)?.alias ?? state.agents.find((a) => a.id === id)?.name ?? 'Dihapus';
/** Akun Muse dan AI lain. */
const candidates = () => [...state.accounts.map((a) => ({ id: a.id, name: a.alias })), ...state.agents];
/** Anggota yang diminta menjawab pesan berikutnya. Kosong berarti semua. */
let groupTo = [];
const chosenMembers = (g) => g.members.filter((m) => !groupTo.length || groupTo.includes(m));
function museCalls(g) {
  const isMuse = (id) => state.accounts.some((a) => a.id === id);
  const chosen = chosenMembers(g);
  return chosen.filter(isMuse).length + (g.mode === 'review' && chosen.length > 1 && isMuse(chosen[0]) ? 1 : 0);
}
function setGroupTo(ids) {
  groupTo = ids;
  renderGroups();
}

function renderGroups() {
  const g = group();
  if (!g) groupId = null;
  if (panel && !g?.members.includes(panel)) closePanel();
  groupTo = groupTo.filter((id) => g?.members.includes(id));
  $('group-to').replaceChildren(...(groupTo.length ? ['Untuk:', ...groupTo.map((id) => h('button', {
    type: 'button', textContent: `${alias(id)} ✕`, ariaLabel: `Batal memilih ${alias(id)}`,
    onclick: () => { setGroupTo(groupTo.filter((x) => x !== id)); $('group-text').focus(); },
  }))] : []));
  $('group-name').textContent = g ? g.name : 'Grup';
  $('group-meta').textContent = g ? `${MODES[g.mode][0]} · ${museCalls(g)} pesan Muse tiap kirim` : '';
  $('group-live').hidden = !g?.members.some((id) => state.accounts.some((a) => a.id === id));
  $('group-members').hidden = !g;
  const roster = $('group-members');
  const focused = roster.contains(document.activeElement) ? document.activeElement.dataset.id : null;
  roster.replaceChildren(...(g?.members.map((id) => {
    const account = state.accounts.find((a) => a.id === id);
    const agent = state.agents.find((a) => a.id === id);
    const name = alias(id);
    const face = avatar(account ?? { id, alias: name });
    face.setAttribute('aria-hidden', 'true');
    if (!account) face.querySelector('i').remove();
    const label = h('span', { className: 'member-label' }, h('b', { textContent: name }),
      h('span', { className: 'meta', textContent: account ? 'Buka Muse' : AGENT_KINDS[agent?.kind] ?? 'Akun dihapus' }));
    if (!account) return h('span', { className: 'group-member' }, face, label);
    const button = h('button', { type: 'button', className: 'group-member', title: `Buka Muse · ${name}`,
      ariaLabel: `Buka halaman Muse ${name}`, ariaPressed: String(panel === id),
      onclick: (e) => openPanel(id, e.currentTarget),
    }, face, label);
    button.setAttribute('aria-controls', 'group-live');
    button.dataset.id = id;
    return button;
  }) ?? []));
  if (focused) [...roster.children].find((button) => button.dataset.id === focused)?.focus({ preventScroll: true });
  syncGroupPanel();
  $('groups').hidden = Boolean(g);
  $('add-group').hidden = Boolean(g);
  $('group-prompts').hidden = !g || !state.prompts.length;
  for (const id of ['all-groups', 'edit-group', 'group-discuss', 'group-messages', 'group-composer']) $(id).hidden = !g;
  $('groups').replaceChildren(...(state.groups.length ? state.groups.map((x) => h('li', {}, h('button', { onclick: () => openGroup(x.id) },
    h('b', { textContent: x.name }),
    h('span', { className: 'meta', textContent: `${MODES[x.mode][0]} · ${x.members.map(alias).join(', ')}` }))))
    : [h('li', { className: 'blank', textContent: 'Belum ada grup. Di grup, satu pesan dijawab oleh beberapa akun Muse sekaligus.' })]));
}

function openGroup(id) {
  closePanel();
  groupId = id;
  $('group-discuss').disabled = true;
  groupShown = '';
  groupTo = [];
  $('group-text').value = '';
  $('group-messages').replaceChildren(h('p', { className: 'blank', textContent: 'Membuka grup…' }));
  renderGroups();
  pollGroup();
}
$('all-groups').onclick = () => { groupId = null; renderGroups(); pollGroup(); };

const AGENT_KINDS = { api: 'API', claude: 'Claude Code', codex: 'Codex' };
/** Foto profil. Akun Muse membuka halaman aslinya; AI lain hanya punya keterangan. */
function profile(id, name, waiting) {
  const a = state.accounts.find((x) => x.id === id);
  const agent = state.agents.find((x) => x.id === id);
  const face = avatar(a ?? { id, alias: name });
  if (!a) face.querySelector('i').remove();
  if (!a && !agent) return h('span', { className: 'who' }, face);
  if (waiting) face.append(h('em', { textContent: '!' }));
  const b = h('button', {
    type: 'button', className: 'who',
    title: a ? 'Buka halaman Muse' : 'Tentang AI ini',
    ariaLabel: `${a ? 'Buka halaman Muse' : 'Tentang'} ${name}${waiting ? ', menunggu persetujuan' : ''}`,
    onclick: (e) => (a ? openPanel(id, e.currentTarget) : toast(`${name} · ${AGENT_KINDS[agent.kind]} · ${agent.model || 'model bawaan'}. AI ini tidak punya halaman Muse.`)),
  }, face);
  b.dataset.id = id;
  return b;
}

function groupMessage(m, approvals) {
  const approve = m.status === 'answering' && approvals.includes(m.account_id);
  const waiting = m.status === 'waiting' || m.status === 'answering';
  const text = m.status === 'waiting' ? 'Menunggu giliran…' : m.status === 'answering' ? (approve ? 'Menunggu persetujuan Anda. Klik foto profilnya.' : 'Sedang menjawab…')
    : m.status === 'failed' ? ERRORS[m.error] ?? detail(m.error) ?? 'Gagal menjawab.' : m.text;
  const kind = !m.account_id ? 'user' : waiting ? 'wait' : m.status === 'failed' ? 'failed' : m.summary ? 'summary' : '';
  const bubble = h('div', { className: `msg ${kind}`, textContent: text });
  if (!m.account_id) {
    return h('div', { className: 'said' },
      m.to.length ? h('b', { className: 'to', textContent: `untuk ${m.to.map(alias).join(', ')}` }) : null, bubble);
  }
  return h('div', { className: 'said member' }, profile(m.account_id, m.name, approve),
    h('div', {}, h('b', { textContent: m.summary ? `${m.name} · kesimpulan` : m.name }), bubble));
}

function pollGroup() {
  clearTimeout(groupTimer);
  groupRun++;
  if (groupId && groupVisible()) loadGroup(groupRun);
}
async function loadGroup(run) {
  let wait = 2000;
  try {
    const { group: g, running, approvals } = await api('GET', `/groups/${groupId}`);
    if (run !== groupRun) return;
    $('group-stop').hidden = !running;
    $('group-send').hidden = running;
    const asked = g.messages.findLastIndex((m) => !m.account_id);
    $('group-discuss').disabled = running || !g.messages.slice(asked + 1).some((m) => m.status === 'done');
    const key = JSON.stringify([g.messages, approvals]);
    if (key !== groupShown) {
      const box = $('group-messages');
      const atEnd = !groupShown || box.scrollHeight - box.scrollTop - box.clientHeight < 80;
      groupShown = key;
      box.replaceChildren(...(g.messages.length ? g.messages.map((m) => groupMessage(m, approvals)) : [h('p', { className: 'blank', textContent: MODES[g.mode][1] })]));
      if (atEnd) box.scrollTop = box.scrollHeight;
    }
  } catch (e) {
    if (run !== groupRun || e.code === 'belum_terhubung') return;
    if (e.code === 'tidak_ditemukan') {
      state.groups = state.groups.filter((g) => g.id !== groupId);
      return renderGroups();
    }
    toast(message(e));
    wait = 10000;
  }
  groupTimer = setTimeout(() => loadGroup(run), wait);
}

$('group-composer').onsubmit = guard(async (e) => {
  e.preventDefault();
  const id = groupId;
  const text = $('group-text').value;
  if (!text.trim() || $('group-send').disabled || $('group-send').hidden) return;
  $('group-send').disabled = true;
  try {
    await api('POST', `/groups/${id}/send`, { text, skill_id: $('group-skill').value || null, to: groupTo });
    if (groupId === id && $('group-text').value === text) $('group-text').value = '';
    if (groupId === id) setGroupTo([]);
    pollGroup();
  } finally {
    $('group-send').disabled = false;
  }
});
$('group-discuss').onclick = () => {
  const g = group();
  const muse = g.members.filter((id) => state.accounts.some((a) => a.id === id)).length;
  const rounds = field('Banyaknya putaran', {}, 'select');
  rounds.input.append(...[1, 2, 3].map((n) => h('option', { value: n, textContent: `${n} putaran · ${n * muse} pesan Muse` })));
  ask({
    title: 'Diskusikan jawaban', ok: 'Mulai diskusi',
    body: [h('p', { textContent: 'Anggota bergiliran menanggapi jawaban terakhir. Anda bisa menghentikannya kapan saja.' }), ...rounds.nodes],
    submit: async () => {
      await api('POST', `/groups/${g.id}/discuss`, { rounds: Number(rounds.input.value) });
      pollGroup();
    },
  });
};
$('group-stop').onclick = guard(async () => { await api('POST', `/groups/${groupId}/stop`); pollGroup(); });

function editGroup(g) {
  const people = candidates();
  if (people.length < 2) return toast('Tambahkan minimal dua akun, atau AI lain lewat Pengaturan.');
  const name = field('Nama grup', { required: true, maxLength: 60, value: g?.name ?? '', placeholder: 'Misalnya Tim riset' });
  const mode = field('Cara menjawab', {}, 'select');
  mode.input.append(...Object.entries(MODES).map(([value, [label, text]]) => h('option', { value, textContent: `${label}: ${text}` })));
  mode.input.value = g?.mode ?? 'parallel';
  const first = field('Anggota pertama', {}, 'select');
  first.input.append(...people.map((a) => h('option', { value: a.id, textContent: a.name })));
  first.input.value = g?.members[0] ?? people[0].id;
  const boxes = people.map((a) => h('input', { type: 'checkbox', value: a.id, checked: g ? g.members.includes(a.id) : false }));
  ask({
    title: g ? `Atur ${g.name}` : 'Buat grup', ok: 'Simpan',
    body: [...name.nodes, ...mode.nodes,
      h('label', { textContent: 'Anggota' }), ...boxes.map((b, i) => h('label', { className: 'check' }, b, people[i].name)),
      ...first.nodes,
      g ? h('div', { className: 'row' },
        h('button', { type: 'button', textContent: 'Ekspor obrolan', onclick: () => { $('dialog').close(); guard(exportGroup)(g); } }),
        h('button', { type: 'button', className: 'danger', textContent: 'Hapus grup', onclick: () => { $('dialog').close(); removeGroup(g); } })) : ''],
    submit: async () => {
      const chosen = boxes.filter((b) => b.checked).map((b) => b.value);
      const body = { name: name.input.value, mode: mode.input.value, members: [...new Set([first.input.value, ...chosen])] };
      const saved = g ? await api('PATCH', `/groups/${g.id}`, body) : await api('POST', '/groups', body);
      const entry = { id: saved.id, name: saved.name, mode: saved.mode, members: saved.members };
      state.groups = g ? state.groups.map((x) => (x.id === g.id ? entry : x)) : [...state.groups, entry];
      if (g) renderGroups(); else openGroup(saved.id);
    },
  });
}
function removeGroup(g) {
  ask({
    title: `Hapus ${g.name}?`, ok: 'Hapus grup', danger: true,
    body: [h('p', { textContent: 'Percakapan grup ini dihapus dari laptop. Obrolan sampingannya di Muse tetap ada.' })],
    submit: async () => {
      await api('DELETE', `/groups/${g.id}`);
      state.groups = state.groups.filter((x) => x.id !== g.id);
      renderGroups();
      pollGroup();
    },
  });
}
$('add-group').onclick = () => editGroup(null);
$('edit-group').onclick = () => editGroup(group());
