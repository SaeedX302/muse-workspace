// --- Tampilan asli: halaman Muse disiarkan dari laptop ---

let mode = localStorage.getItem('tampilan') === 'teks' ? 'teks' : 'asli';
let live = null;
/** Anggota grup yang halaman aslinya sedang terbuka di samping obrolan grup. */
let panel = null;
let panelTrigger = null;

function setMode(next) {
  mode = next;
  localStorage.setItem('tampilan', mode);
  document.querySelector('.chat').dataset.mode = mode;
  const label = mode === 'asli' ? 'Mode teks' : 'Tampilan asli';
  $('mode').replaceChildren(icon(mode === 'asli' ? 'text' : 'screen'), h('span', { textContent: label }));
  $('mode').ariaLabel = $('mode').title = label;
  shown = '';
  $('chat-status').textContent = '';
  setNotice(null);
  if (chatVisible()) pollSoon();
}
$('mode').onclick = () => setMode(mode === 'asli' ? 'teks' : 'asli');
$('with-skill').onclick = () => { if ($('composer').classList.toggle('open')) $('text').focus(); };

function closeLive() {
  if (!live) return;
  const { ws } = live;
  live = null;
  ws.close();
}

const tell = (input) => { if (live?.ws.readyState === WebSocket.OPEN) live.ws.send(JSON.stringify(input)); };
function tellSize() {
  const { clientWidth: w, clientHeight: h } = $('live');
  if (!live || !w || !h) return;
  Object.assign(live, { w, h });
  tell({ t: 'size', w, h, dpr: devicePixelRatio });
}

/** Panel grup memakai kanvas dan pemberitahuan yang sama, karena hanya satu halaman yang disiarkan. */
function syncGroupPanel() {
  $('group-live').toggleAttribute('data-open', Boolean(panel));
  $('live-member').hidden = $('close-live').hidden = !panel;
  $('live-member').textContent = panel ? alias(panel) : '';
  $('group-live-empty').hidden = Boolean(panel);
  for (const button of $('group-members').querySelectorAll('button')) {
    button.ariaPressed = String(button.dataset.id === panel);
  }
}

function openPanel(id, trigger) {
  if (panel === id && live) return;
  closeLive();
  panel = id;
  panelTrigger = trigger;
  $('group-live').append($('notice'), $('live'));
  syncGroupPanel();
  setNotice(null);
  openLive();
  if (!wide.matches) $('close-live').focus({ preventScroll: true });
}
function closePanel() {
  if (!panel) return;
  const id = panel;
  closeLive();
  panel = null;
  $('prompts').before($('notice'));
  $('composer').before($('live'));
  syncGroupPanel();
  setNotice(null);
  const trigger = panelTrigger?.isConnected ? panelTrigger : [...$('group-members').children].find((b) => b.dataset.id === id);
  trigger?.focus({ preventScroll: true });
  panelTrigger = null;
}
$('close-live').onclick = closePanel;
function resumeLive() {
  if (chatVisible()) return pollSoon();
  closeLive();
  if (panel) openLive();
}

function openLive() {
  closeLive();
  const id = panel ?? current;
  const inGroup = panel && groupId;
  if (!id || !(panel ? groupVisible() : chatVisible())) return;
  const wanted = () => (inGroup ? panel === id && groupId === inGroup : !panel && current === id && mode === 'asli');
  const query = inGroup ? `?group=${encodeURIComponent(inGroup)}` : '';
  const ws = new WebSocket(`${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/api/accounts/${id}/view${query}`);
  ws.binaryType = 'blob';
  const me = { ws, id, frame: 0, w: 0, h: 0 };
  live = me;
  $('canvas').width = 0;
  $('live-status').textContent = 'Membuka Muse…';
  ws.onopen = tellSize;
  ws.onmessage = async ({ data }) => {
    if (live !== me) return;
    if (typeof data === 'string') return liveNote(me, JSON.parse(data));
    const order = ++me.frame;
    const image = await createImageBitmap(data).catch(() => null);
    // Gambar yang lebih baru mungkin sudah tiba selama yang ini dibaca.
    if (!image || live !== me || order < me.frame) return;
    const canvas = $('canvas');
    if (canvas.width !== image.width || canvas.height !== image.height) Object.assign(canvas, { width: image.width, height: image.height });
    canvas.getContext('2d').drawImage(image, 0, 0);
    image.close();
    $('live-status').textContent = '';
  };
  ws.onclose = () => {
    if (live !== me) return;
    live = null;
    $('live-status').textContent = 'Sambungan terputus. Menyambung lagi…';
    setTimeout(async () => {
      if (live || !wanted()) return;
      // Permintaan biasa memunculkan layar pairing bila akses perangkat ini sudah dicabut.
      try { await api('GET', '/state'); } catch (e) { if (e.code === 'belum_terhubung') return; }
      if (!live && wanted()) openLive();
    }, 3000);
  };
}

function liveNote(me, note) {
  if (note.popup) toast('Muse membuka jendela baru di laptop. Selesaikan di sana.');
  if (note.editing !== undefined) {
    if (note.editing && matchMedia('(pointer: coarse)').matches) $('keys').focus();
    if (!note.editing && document.activeElement === $('keys') && matchMedia('(pointer: coarse)').matches) $('keys').blur();
  }
  if (note.link) {
    const url = URL.canParse(note.link) ? new URL(note.link) : null;
    if (url?.protocol === 'https:') setNotice(`Tautan ke ${url.hostname}`, 'Buka tautan', async () => { open(url.href, '_blank', 'noopener'); setNotice(null); });
  }
  if (!note.end || note.end === 'putus') return;
  live = null;
  me.ws.close();
  if (note.end === 'belum_terhubung') return screen('kode');
  $('live-status').textContent = 'Muse belum bisa ditampilkan.';
  if (note.end === 'obrolan_grup_tertutup') {
    return setNotice(message({ code: note.end }), 'Buka akun', async () => { select(me.id, false); go('chat'); });
  }
  const needsLogin = note.end === 'perlu_login';
  setNotice(needsLogin ? 'Login harus diselesaikan di laptop.' : message({ code: note.end }),
    needsLogin ? 'Buka di laptop' : 'Tampilkan di sini',
    needsLogin ? () => resumeAfterLogin(me.id) : async () => { setNotice(null); if (panel) openLive(); else pollSoon(); });
}

/** Login bisa juga berarti izin Google di jendela Muse, jadi sesi yang masih berlaku pun ditunggu. */
async function resumeAfterLogin(id) {
  const a = state.accounts.find((x) => x.id === id);
  if (a) a.logged_in = false;
  await login(id);
}

new ResizeObserver(() => {
  clearTimeout(tellSize.timer);
  tellSize.timer = setTimeout(tellSize, 150);
}).observe($('live'));

// Penunjuk: tetikus diteruskan apa adanya; sentuhan menjadi ketukan atau guliran.
const at = (e) => {
  const box = $('canvas').getBoundingClientRect();
  return { x: ((e.clientX - box.left) / box.width) * (live?.w ?? 0), y: ((e.clientY - box.top) / box.height) * (live?.h ?? 0) };
};
const mouse = (kind, p, held, clicks = 1) => tell({ t: 'mouse', kind, x: p.x, y: p.y, held, clicks });
let touch = null;
let lastClick = { time: 0, x: 0, y: 0, count: 0 };
let moveQueued = null;

$('canvas').addEventListener('pointerdown', (e) => {
  if (!e.isPrimary || e.button !== 0) return;
  e.preventDefault();
  flushKeys();
  $('canvas').setPointerCapture(e.pointerId);
  const p = at(e);
  if (e.pointerType === 'touch') { touch = { ...p, start: p, moved: false }; return; }
  $('keys').focus({ preventScroll: true });
  const again = e.timeStamp - lastClick.time < 400 && Math.hypot(p.x - lastClick.x, p.y - lastClick.y) < 5;
  lastClick = { time: e.timeStamp, ...p, count: again ? lastClick.count + 1 : 1 };
  mouse('down', p, true, lastClick.count);
});
$('canvas').addEventListener('pointermove', (e) => {
  if (!e.isPrimary) return;
  const p = at(e);
  if (e.pointerType === 'touch') {
    if (!touch) return;
    touch.moved ||= Math.hypot(p.x - touch.start.x, p.y - touch.start.y) > 8;
    if (!touch.moved) return;
    tell({ t: 'wheel', ...touch.start, dx: touch.x - p.x, dy: touch.y - p.y });
    Object.assign(touch, p);
    return;
  }
  if (!moveQueued) requestAnimationFrame(() => { mouse('move', moveQueued.p, moveQueued.held); moveQueued = null; });
  moveQueued = { p, held: (e.buttons & 1) === 1 };
});
$('canvas').addEventListener('pointerup', (e) => {
  if (!e.isPrimary || e.button !== 0) return;
  const p = at(e);
  if (e.pointerType !== 'touch') return mouse('up', p, false, lastClick.count);
  if (touch && !touch.moved) {
    mouse('move', p, false);
    mouse('down', p, true);
    mouse('up', p, false);
  }
  touch = null;
});
$('canvas').addEventListener('pointercancel', () => { touch = null; });
$('canvas').addEventListener('contextmenu', (e) => e.preventDefault());
$('canvas').addEventListener('wheel', (e) => {
  e.preventDefault();
  const unit = e.deltaMode === 1 ? 33 : e.deltaMode === 2 ? $('live').clientHeight : 1;
  tell({ t: 'wheel', ...at(e), dx: e.deltaX * unit, dy: e.deltaY * unit });
}, { passive: false });

// Papan ketik: teks lewat kotak tak terlihat, supaya papan ketik ponsel, emoji, dan tempel ikut berfungsi.
const MARK = '​';
const VK = { Backspace: 8, Enter: 13, Escape: 27, PageUp: 33, PageDown: 34, End: 35, Home: 36, ArrowLeft: 37, ArrowUp: 38, ArrowRight: 39, ArrowDown: 40, Delete: 46 };
function press(key, code = key, vk = VK[key], mods = 0) {
  for (const down of [true, false]) tell({ t: 'key', down, key, code, vk, mods });
}
function flushKeys() {
  const value = $('keys').value;
  $('keys').value = MARK;
  const text = value.replaceAll(MARK, '');
  if (text === '\n') press('Enter');
  else if (text) tell({ t: 'text', text });
  return value;
}
$('keys').value = MARK;
$('keys').addEventListener('input', (e) => {
  if (e.isComposing) return;
  // Penanda ikut terhapus berarti pengguna menekan hapus di papan ketik ponsel.
  if (!flushKeys().includes(MARK)) press('Backspace');
});
$('keys').addEventListener('compositionend', flushKeys);
$('keys').addEventListener('keydown', (e) => {
  if (e.isComposing) return;
  const shortcut = (e.ctrlKey || e.metaKey) && !e.altKey && /^[abiyz]$/i.test(e.key);
  if (!VK[e.key] && !shortcut) return;
  e.preventDefault();
  flushKeys();
  const mods = (e.altKey ? 1 : 0) | (e.ctrlKey || e.metaKey ? 2 : 0) | (e.shiftKey ? 8 : 0);
  press(e.key, e.code, e.keyCode, mods);
});
$('type').onclick = () => $('keys').focus();
