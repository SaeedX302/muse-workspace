// Jalankan dengan node --test host/tests/empty_chat.test.js
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const { test } = require('node:test');
const vm = require('node:vm');

function run(script, elements, action = 'open', window = {}) {
  const source = readFileSync(join(__dirname, '../src/scripts', script + '.js'), 'utf8');
  const document = {
    querySelector: (selector) => selector.split(', ').map((s) => elements[s]).find(Boolean),
    querySelectorAll: () => elements.editor ? [elements.editor] : [],
  };
  return JSON.parse(vm.runInNewContext(source.replace('__ACTION__', action), { document, window }));
}

test('kotak pesan tanpa riwayat masih perlu pemeriksaan sesi', () => {
  const page = {
    '[data-testid="hatch-chat-switcher-trigger"]': {},
    editor: { getBoundingClientRect: () => ({ width: 300 }), checkVisibility: () => true, closest: () => null },
  };
  assert.equal(run('read_chat', page).emptyStart, true);
  assert.equal(run('read_chat', page).ok, false);
  assert.equal(run('read_chat', { ...page, 'input[type="password"]': {} }).loggedIn, false);
  assert.equal(run('read_chat', { ...page, editor: null }).emptyStart, false);
});

test('buat satu obrolan sampingan meski obrolan utama sudah berisi pesan', () => {
  let clicks = 0;
  const window = {};
  const button = { textContent: 'New side chat', click: () => clicks++ };
  const page = {
    '[data-message-item]': {},
    '[data-testid="hatch-side-chats-panel-content"]': { querySelectorAll: () => [button] },
  };
  for (const extra of [
    { '[data-testid="hatch-side-chats-panel-loading"]': {} },
    { '[data-testid="hatch-chat-search-field"]': { value: 'uji' } },
    { 'input[type="password"]': {} },
  ]) assert.equal(run('main_chat', { ...page, ...extra }, 'open', window).ok, false);
  assert.equal(run('main_chat', page, 'main', window).ok, true);
  assert.equal(clicks, 0);
  assert.equal(run('main_chat', page, 'open', window).ok, true);
  assert.equal(run('main_chat', page, 'open', window).ok, true);
  assert.equal(clicks, 1);
  assert.equal(run('main_chat', page, 'new', window).ok, true);
  assert.equal(clicks, 2);
});

test('akun dengan riwayat hanya membuat obrolan baru atas permintaan', () => {
  let clicks = 0;
  const page = {
    '[data-testid="hatch-thread-row"]': { getAttribute: () => 'page' },
    '[data-testid="hatch-chat-compose"]': { click: () => clicks++ },
  };
  assert.equal(run('main_chat', page).ok, true);
  assert.equal(clicks, 0);
  assert.equal(run('main_chat', page, 'new').ok, true);
  assert.equal(clicks, 1);
});

test('panel kosong diterima hanya setelah selesai dimuat dan tanpa pencarian', () => {
  const page = { '[data-testid="hatch-chat-compose"]': { click: assert.fail } };
  assert.equal(run('main_chat', page).ok, true);
  for (const extra of [
    { '[data-testid="hatch-side-chats-panel-loading"]': {} },
    { '[data-testid="hatch-chat-search-field"]': { value: 'uji' } },
    { '[data-message-item]': {} },
    { '[data-testid="native-auth-access-pane"]': {} },
  ]) assert.equal(run('main_chat', { ...page, ...extra }).ok, false);
});

test('layar login yang macet dimuat ulang sekali, hanya bila sesinya sah', async () => {
  const source = readFileSync(join(__dirname, '../src/scripts/quota.js'), 'utf8');
  const saved = {};
  let now = 1000;
  let status = 401;
  const moves = [];
  const context = vm.createContext({
    window: {}, location: { replace: (url) => moves.push(url) }, Date: { now: () => now },
    sessionStorage: { getItem: (k) => saved[k] ?? null, setItem: (k, v) => { saved[k] = v; } },
    document: { querySelector: () => ({}), querySelectorAll: () => { throw new Error('skrip kuota tidak boleh dimuat di layar login'); } },
    fetch: async () => ({ status, ok: status === 200 }),
  });
  const read = async () => {
    vm.runInContext(source, context);
    await new Promise(setImmediate);
    return JSON.parse(vm.runInContext(source, context));
  };
  assert.equal((await read()).loggedIn, false);
  now += 60000;
  status = 200;
  assert.equal((await read()).loggedIn, true);
  assert.deepEqual(moves, []);
  now += 9000;
  await read();
  await read();
  assert.deepEqual(moves, ['/']);
});

test('tombol Pakai VPN hanya ada di waiting list dan terbaca sekali', () => {
  const source = readFileSync(join(__dirname, '../src/scripts/waitlist.js'), 'utf8');
  let button = null;
  let heading = 'Muse';
  let chat = null;
  const document = {
    querySelector: () => chat, querySelectorAll: () => [{ textContent: heading }], getElementById: () => button,
    createElement: () => ({ style: {}, remove: () => { button = null; } }), body: { append: (e) => { button = e; } },
  };
  const location = { pathname: '/' };
  const context = vm.createContext({ document, location, window: {}, setTimeout: () => {} });
  const clicked = () => JSON.parse(vm.runInContext(source, context)).clicked;
  assert.equal(clicked(), false);
  assert.equal(button, null);
  heading = 'You’re on the waitlist';
  chat = {};
  clicked();
  assert.equal(button, null);
  chat = null;
  assert.equal(clicked(), false);
  button.onclick();
  assert.equal(clicked(), true);
  assert.equal(clicked(), false);
  heading = 'Muse';
  clicked();
  assert.equal(button, null);
  location.pathname = '/access/waitlist';
  clicked();
  assert.ok(button);
});
