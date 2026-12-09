// Fuegt mehrere Screenshots aus test/out zu einer Uebersichts-PNG zusammen (zum schnellen Ansehen).
//   node test/montage.mjs <Teilstring-im-Dateinamen>[,<Teilstring>...] [--cols=4] [--w=300] [--out=montage.png]
// Beispiel: node test/montage.mjs desktop-light__verschieben --cols=5
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { Browser, registerCleanup } from './lib/browser.mjs';
import { Tab } from './lib/tab.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const args = process.argv.slice(2);
const pats = (args.find((a) => !a.startsWith('--')) || '').split(',').filter(Boolean);
const opt = Object.fromEntries(args.filter((a) => a.startsWith('--')).map((a) => { const [k, v] = a.slice(2).split('='); return [k, v === undefined ? true : v]; }));
const dir = path.resolve(String(opt.dir || path.join(here, 'out')));
const cols = +(opt.cols || 4), w = +(opt.w || 300);
const files = fs.readdirSync(dir).filter((f) => f.endsWith('.png') && !f.startsWith('montage') && (!pats.length || pats.some((p) => f.includes(p)))).sort();
if (!files.length) { console.error('Keine passenden PNG-Dateien in ' + dir); process.exit(1); }
const outName = String(opt.out || 'montage.png');
const html = `<!DOCTYPE html><meta charset="utf-8"><style>body{margin:0;background:#333;color:#fff;font:11px sans-serif}
.g{display:grid;grid-template-columns:repeat(${cols},${w}px);gap:6px;padding:6px;align-items:start}
figure{margin:0}img{width:${w}px;display:block}figcaption{word-break:break-all;padding:2px 0}</style>
<div class="g">${files.map((f) => `<figure><img src="${f}"><figcaption>${f.replace(/\.png$/, '')}</figcaption></figure>`).join('')}</div>`;
const htmlFile = path.join(dir, '_montage.html');
fs.writeFileSync(htmlFile, html);
const browser = new Browser();
registerCleanup(browser);
try {
  const cdp = await browser.launch();
  const tab = new Tab(cdp);
  await tab.init();
  await tab.setViewport({ w: cols * (w + 6) + 6, h: 800, mobile: false, dsf: 1 });
  await tab.navigate(pathToFileURL(htmlFile).href);
  await new Promise((r) => setTimeout(r, 500));
  const h = await tab.eval('document.documentElement.scrollHeight');
  await tab.setViewport({ w: cols * (w + 6) + 6, h: Math.min(h, 8000), mobile: false, dsf: 1 });
  await new Promise((r) => setTimeout(r, 300));
  await tab.screenshot(path.join(dir, outName));
  console.log('Geschrieben: ' + path.join(dir, outName) + ` (${files.length} Bilder)`);
} finally {
  await browser.kill();
  try { fs.rmSync(htmlFile, { force: true }); } catch (e) { /* egal */ }
}
