// --- Jelajahi ---

const PRODUCTS = 'https://raw.githubusercontent.com/ncholis/muse-workspace/main/produk.json';
let productsLoaded = false;

/** Daftarnya dari internet, jadi hanya tautan Lynk yang boleh menjadi tombol. */
function renderProducts(list) {
  const items = list.filter((p) => p?.name && /^https:\/\/lynk\.id\//.test(p.url));
  $('products').replaceChildren(...(items.length ? items.map((p) => h('li', {},
    h('div', {}, h('div', { className: 'meta', textContent: p.type ?? '' }), h('b', { textContent: p.name }), h('p', { textContent: p.description ?? '' })),
    h('a', { className: 'button', href: p.url, target: '_blank', rel: 'noopener noreferrer', textContent: 'Lihat & beli', ariaLabel: `Lihat & beli ${p.name}` })))
    : [h('li', { className: 'blank', textContent: 'Belum ada produk.' })]));
}
async function loadProducts() {
  if (productsLoaded) return;
  productsLoaded = true;
  try {
    const res = await fetch(PRODUCTS);
    if (!res.ok) throw new Error(res.status);
    renderProducts(await res.json());
  } catch (_) {
    productsLoaded = false;
    $('products').replaceChildren(h('li', { className: 'blank', textContent: 'Daftar produk belum bisa dimuat. Buka lagi tab ini untuk mencoba ulang.' }));
  }
}
