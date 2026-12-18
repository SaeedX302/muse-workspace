// Di halaman waiting list, pasang tombol Pakai VPN. `clicked` bernilai true sekali setelah tombolnya ditekan.
(() => {
  const listed = location.pathname.startsWith('/access/waitlist') ||
    (!document.querySelector('[role="log"]') &&
      [...document.querySelectorAll('h1')].some((e) => /waitlist|waiting list|daftar tunggu/i.test(e.textContent)));
  let button = document.getElementById('mw-vpn');
  if (!listed) {
    button?.remove();
    return JSON.stringify({ clicked: false });
  }
  if (!button) {
    button = document.createElement('button');
    button.id = 'mw-vpn';
    button.type = 'button';
    button.textContent = 'Pakai VPN';
    button.style.cssText = 'position:fixed;left:50%;bottom:32px;transform:translateX(-50%);z-index:2147483647;padding:14px 28px;border:0;border-radius:999px;background:#0064e0;color:#fff;font:600 16px system-ui;cursor:pointer';
    button.onclick = () => {
      button.disabled = true;
      button.textContent = 'Menghubungkan VPN…';
      window.__mwVpn = true;
      // Bila berhasil, jendela ini ditutup dan dibuka ulang, jadi tulisan berikut hanya terlihat saat gagal.
      setTimeout(() => { button.disabled = false; button.textContent = 'VPN belum tersambung. Coba lagi'; }, 30000);
    };
    document.body.append(button);
  }
  const clicked = window.__mwVpn === true;
  window.__mwVpn = false;
  return JSON.stringify({ clicked });
})()
