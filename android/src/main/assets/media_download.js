(() => {
  if (window !== window.top) return;
  const limit = 128 * 1024 * 1024;
  let captured;
  let current;
  const local = url => url.startsWith(`blob:${location.origin}/`) || url.startsWith('data:');
  const read = async url => {
    const response = await fetch(url);
    if (!response.ok) throw new Error();
    const blob = await response.blob();
    if (blob.size > limit) throw new Error();
    return blob;
  };
  function capture(anchor) {
    if (!(anchor instanceof HTMLAnchorElement) || !anchor.hasAttribute('download') || !local(anchor.href)) return;
    if (captured?.url === anchor.href) return;
    const entry = { url: anchor.href, blob: read(anchor.href).catch(() => null) };
    captured = entry;
    setTimeout(() => { if (captured === entry) captured = null; }, 30000);
  }
  document.addEventListener('click', e => capture(e.composedPath().find(node => node instanceof HTMLAnchorElement)), true);
  // Tautan unduhan buatan Muse juga bisa diklik sebelum ditambahkan ke dokumen.
  const click = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () {
    capture(this);
    return click.call(this);
  };
  window.museReadDownload = async (token, url, offset) => {
    const send = value => museDownloadResult.postMessage(JSON.stringify({ token, ...value }));
    try {
      if (offset < 0) {
        current = null;
        if (!local(url)) throw new Error();
        const blob = await (captured?.url === url ? captured.blob : read(url));
        if (!blob) throw new Error();
        current = blob;
        captured = null;
        send({ size: blob.size, mime: blob.type });
      } else {
        const bytes = new Uint8Array(await current.slice(offset, offset + 192 * 1024).arrayBuffer());
        let binary = '';
        for (let i = 0; i < bytes.length; i += 8192) {
          binary += String.fromCharCode(...bytes.subarray(i, i + 8192));
        }
        send({ data: btoa(binary) });
      }
    } catch (_) {
      send({ failed: true });
    }
  };
  window.museClearDownload = () => { current = null; };
})();
