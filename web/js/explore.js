// --- Jelajahi ---

const PRODUCTS = 'https://raw.githubusercontent.com/ncholis/muse-workspace/main/produk.json';
let productsLoaded = false;

const NEW_MS = 14 * 24 * 60 * 60 * 1000;

const isNew = (p) => Date.now() - Date.parse(p.added) < NEW_MS;

function flame() {
  const ns = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(ns, 'svg');
  svg.setAttribute('viewBox', '0 0 120 150');
  svg.setAttribute('aria-hidden', 'true');
  svg.setAttribute('class', 'flame');
  for (const d of [
    'M58 4C66 30 100 48 104 92 107 126 86 150 60 150 32 150 12 128 15 96 17 76 30 66 34 46 42 54 45 62 46 70 58 52 62 28 58 4Z',
    'M62 52C66 72 88 82 88 110 88 134 76 150 59 150 42 150 29 136 30 116 31 102 40 96 42 82 48 88 50 94 51 99 60 88 64 70 62 52Z',
    'M60 98C63 110 74 116 74 130 74 142 68 150 59 150 50 150 44 142 45 132 46 122 56 114 60 98Z',
  ]) {
    const path = document.createElementNS(ns, 'path');
    path.setAttribute('d', d);
    svg.append(path);
  }
  return svg;
}

function productCard(p) {
  const fresh = isNew(p);
  const type = p.type || 'Produk';
  const since = fresh && new Date(p.added).toLocaleDateString('id-ID', { day: 'numeric', month: 'short' });
  return h('li', { className: fresh ? 'hot' : '' },
    h('div', {},
      h('h3', { textContent: p.name }),
      p.description ? h('p', { textContent: p.description }) : null,
      h('span', { className: 'kind', textContent: fresh ? `${type} baru, masuk ${since}` : type }),
      h('a', { className: 'button', href: p.url, target: '_blank', rel: 'noopener noreferrer', textContent: 'Lihat & beli', ariaLabel: `Lihat & beli ${p.name}` })),
    fresh ? flame() : null);
}

/** Daftarnya dari internet, jadi hanya tautan Lynk yang boleh menjadi tombol. */
function renderProducts(list) {
  const items = list.filter((p) => p?.name && /^https:\/\/lynk\.id\//.test(p.url)).sort((a, b) => isNew(b) - isNew(a));
  $('products').replaceChildren(...(items.length ? items.map(productCard) : [h('li', { className: 'blank', textContent: 'Belum ada produk.' })]));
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
