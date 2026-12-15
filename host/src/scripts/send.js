// Mengisi kotak pesan. Pengiriman dilakukan submit.js.
(() => {
  const add = __TEXT__;
  const el = [...document.querySelectorAll('textarea, [contenteditable="true"], [role="textbox"]')]
    .filter((e) => !e.disabled && !e.readOnly && e.getBoundingClientRect().width >= 80)
    .sort((a, b) => b.getBoundingClientRect().bottom - a.getBoundingClientRect().bottom)[0];
  if (!el) return JSON.stringify({ ok: false, error: 'kotak pesan tidak ditemukan' });
  el.focus();
  const old = (el.value ?? el.innerText).trim();
  const text = __APPEND__ && old ? `${old}\n${add}` : add;
  if (el.tagName === 'TEXTAREA') {
    Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value').set.call(el, text);
    el.dispatchEvent(new Event('input', { bubbles: true }));
  } else {
    getSelection().selectAllChildren(el);
    document.execCommand('insertText', false, text);
  }
  const squash = (s) => s.replace(/\s+/g, '');
  const ok = squash(el.value ?? el.innerText).includes(squash(text));
  return JSON.stringify(ok ? { ok } : { ok, error: 'kotak pesan menolak teks' });
})()
