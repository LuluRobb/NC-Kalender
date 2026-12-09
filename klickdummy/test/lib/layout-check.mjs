// Layout-Pruefung. Die Funktion wird per toString() in die Seite injiziert und
// muss deshalb voellig eigenstaendig sein (keine Closure-Variablen, keine Imports).
//
// Rueckgabe: Liste von Befunden { type, sel, detail, w, h }.
// Typen:
//   doc-scroll-x / doc-scroll-y   Seite selbst scrollt (Dokument-Scrollbar moeglich)
//   doc-scrollbar                 Dokument-Scrollbar nimmt Platz (innerWidth > clientWidth)
//   scrollbar-v / scrollbar-h     Element zeigt eine sichtbare Scrollbar (belegt Platz)
//   scrollable                    Element ist scrollbar (Inhalt groesser), Scrollbar evtl. versteckt
//   clipped                       overflow hidden schneidet Inhalt ab (ohne Ellipsis)
//   ellipsis                      Text wird mit Auslassungspunkten gekuerzt (Absicht, nur Info)
//   text-out-x / text-out-y       Text ragt seitlich bzw. senkrecht aus seinem Container/Clipper
//   text-out-box                  Text ragt aus der eigenen Box (ohne Clipper)
//   out-of-phone                  Element ragt ueber den Rahmen des Telefons hinaus (wird abgeschnitten)
//   out-of-viewport               Element ausserhalb des Fensters
//   tap-small                     klickbares Element kleiner als 28 px (Info)
//   covered-by-fab                Termin/Tageszelle zu mehr als 25 % vom Plus-Button verdeckt
//   misaligned                    Spaltenkoepfe/Ganztagsleiste passen nicht zu den Spalten der Zeitachse
export function layoutCheck(opts) {
  opts = opts || {};
  const issues = [];
  const seen = new Set();
  const root = document.documentElement;
  const phone = document.getElementById('phone');
  const csCache = new Map();
  const gcs = (el) => { let c = csCache.get(el); if (!c) { c = getComputedStyle(el); csCache.set(el, c); } return c; };

  function one(e) {
    if (e === document.body) return 'body';
    let s = e.tagName.toLowerCase();
    if (e.id) s += '#' + e.id;
    const raw = typeof e.className === 'string' ? e.className : ((e.className && e.className.baseVal) || '');
    const c = raw.trim().split(/\s+/).filter((x) => x && !/^(lift|ph|enter|anim-r|anim-l|show|hi|on|td|sel|hl|out|ro|dis)$/.test(x));
    if (c.length) s += '.' + c.join('.');
    return s;
  }
  function sel(el) {
    let s = one(el);
    const p = el.parentElement;
    if (p && p !== document.body && !el.id) s = one(p) + ' > ' + s;
    return s;
  }
  function add(type, el, detail) {
    const key = type + '|' + sel(el) + '|' + (opts.dedupeDetail ? detail : '');
    if (seen.has(key)) return;
    seen.add(key);
    const r = el.getBoundingClientRect();
    issues.push({ type, sel: sel(el), detail: detail || '', w: Math.round(r.width), h: Math.round(r.height) });
  }
  function visible(el) {
    const r = el.getBoundingClientRect();
    if (r.width <= 0 || r.height <= 0) return false;
    for (let e = el; e && e !== document.documentElement; e = e.parentElement) {
      const c = gcs(e);
      if (c.display === 'none' || c.visibility === 'hidden' || c.opacity === '0') return false;
    }
    return true;
  }
  function padBox(el) {
    const r = el.getBoundingClientRect();
    return { l: r.left + el.clientLeft, t: r.top + el.clientTop, r: r.left + el.clientLeft + el.clientWidth, b: r.top + el.clientTop + el.clientHeight };
  }
  function clippers(el, stopAt) {
    const out = [];
    for (let e = el.parentElement; e && e !== document.documentElement; e = e.parentElement) {
      if (e === stopAt) break;
      const c = gcs(e);
      if (c.overflowX !== 'visible' || c.overflowY !== 'visible') out.push({ el: e, ox: c.overflowX, oy: c.overflowY });
    }
    return out;
  }
  const f = (n) => Math.round(n * 10) / 10;

  /* --- Dokument --- */
  const vw = window.innerWidth, vh = window.innerHeight;
  if (root.scrollHeight > root.clientHeight + 1) add('doc-scroll-y', root, `scrollHeight ${root.scrollHeight} > clientHeight ${root.clientHeight} (Fenster ${vw}x${vh})`);
  if (root.scrollWidth > root.clientWidth + 1) add('doc-scroll-x', root, `scrollWidth ${root.scrollWidth} > clientWidth ${root.clientWidth} (Fenster ${vw}x${vh})`);
  if (vw - root.clientWidth > 1) add('doc-scrollbar', root, `Scrollbar belegt ${vw - root.clientWidth}px Breite`);
  if (vh - root.clientHeight > 1) add('doc-scrollbar', root, `horizontale Scrollbar belegt ${vh - root.clientHeight}px Hoehe`);

  const scope = opts.scope === 'phone' ? phone : document.body;
  const all = Array.from(scope.querySelectorAll('*')).filter((e) => !(e instanceof SVGElement && e.tagName.toLowerCase() !== 'svg'));
  if (scope === phone) all.unshift(phone);

  const inPhone = (el) => phone && phone.contains(el);
  const ph = phone ? padBox(phone) : null;

  for (const el of all) {
    if (el === document.body || el === root) continue;
    if (!visible(el)) continue;
    const c = gcs(el);
    const isSvg = el instanceof SVGElement;
    if (isSvg) {
      // SVG nur auf Ausserhalb pruefen
    } else {
      /* --- Scrollbars --- */
      const bl = parseFloat(c.borderLeftWidth) || 0, br = parseFloat(c.borderRightWidth) || 0;
      const bt = parseFloat(c.borderTopWidth) || 0, bb = parseFloat(c.borderBottomWidth) || 0;
      const sbV = el.offsetWidth - el.clientWidth - bl - br;
      const sbH = el.offsetHeight - el.clientHeight - bt - bb;
      const isScrollY = c.overflowY === 'auto' || c.overflowY === 'scroll';
      const isScrollX = c.overflowX === 'auto' || c.overflowX === 'scroll';
      if (c.display !== 'inline' && sbV > 1 && (isScrollY || el.tagName === 'TEXTAREA')) {
        add('scrollbar-v', el, `Scrollbar ${f(sbV)}px breit, scrollHeight ${el.scrollHeight} > clientHeight ${el.clientHeight}`);
      }
      if (c.display !== 'inline' && sbH > 1 && (isScrollX || el.tagName === 'TEXTAREA')) {
        add('scrollbar-h', el, `horizontale Scrollbar ${f(sbH)}px hoch, scrollWidth ${el.scrollWidth} > clientWidth ${el.clientWidth}`);
      }
      if (c.display !== 'inline' && ((isScrollY && el.scrollHeight > el.clientHeight + 1) || (isScrollX && el.scrollWidth > el.clientWidth + 1)) && !(sbV > 1 || sbH > 1)) {
        add('scrollable', el, `scrollbar ohne sichtbare Leiste: scrollHeight ${el.scrollHeight}/${el.clientHeight}, scrollWidth ${el.scrollWidth}/${el.clientWidth}`);
      }
      /* --- abgeschnittener Inhalt bei overflow hidden/clip --- */
      const hid = (v) => v === 'hidden' || v === 'clip';
      if (c.display !== 'inline' && (hid(c.overflowX) || hid(c.overflowY)) && el.tagName !== 'SVG') {
        const hasText = (el.textContent || '').trim().length > 0;
        const exX = hid(c.overflowX) && el.scrollWidth > el.clientWidth + 1;
        const exY = hid(c.overflowY) && el.scrollHeight > el.clientHeight + 1;
        if (hasText && (exX || exY)) {
          const clamp = (c.webkitLineClamp && c.webkitLineClamp !== 'none');
          const ell = (c.textOverflow === 'ellipsis' && c.whiteSpace === 'nowrap' && exX && !exY) || clamp;
          add(ell ? 'ellipsis' : 'clipped', el, `scroll ${el.scrollWidth}x${el.scrollHeight} > client ${el.clientWidth}x${el.clientHeight}; Text: "${(el.textContent || '').trim().replace(/\s+/g, ' ').slice(0, 50)}"`);
        }
      }
      /* --- klickbare Elemente zu klein --- */
      if (inPhone(el) && (el.tagName === 'BUTTON' || el.hasAttribute('data-act')) && !el.classList.contains('mc')) {
        const r = el.getBoundingClientRect();
        if (Math.min(r.width, r.height) < 28) add('tap-small', el, `${f(r.width)}x${f(r.height)} px`);
      }
    }

    /* --- Elemente ausserhalb des Telefon-Rahmens --- */
    if (ph && inPhone(el) && el !== phone) {
      const r = el.getBoundingClientRect();
      const ex = r.left < ph.l - 1 || r.right > ph.r + 1 || r.top < ph.t - 1 || r.bottom > ph.b + 1;
      if (ex) {
        const cl = clippers(el, phone);
        // sichtbarer Teil nach inneren Clippern
        let vl = r.left, vt = r.top, vr = r.right, vb = r.bottom;
        for (const k of cl) { const p = padBox(k.el); vl = Math.max(vl, p.l); vt = Math.max(vt, p.t); vr = Math.min(vr, p.r); vb = Math.min(vb, p.b); }
        if (vr > vl && vb > vt) {
          const out = vl < ph.l - 1 || vr > ph.r + 1 || vt < ph.t - 1 || vb > ph.b + 1;
          if (out) add('out-of-phone', el, `Element [${f(vl)},${f(vt)} - ${f(vr)},${f(vb)}] ragt ueber Rahmen [${f(ph.l)},${f(ph.t)} - ${f(ph.r)},${f(ph.b)}]`);
        }
      }
    } else if (!inPhone(el) && el.id !== 'phone') {
      const r = el.getBoundingClientRect();
      if (r.right > vw + 1 || r.left < -1) add('out-of-viewport', el, `Element [${f(r.left)} - ${f(r.right)}] ausserhalb Fenster 0-${vw}`);
    }
  }

  /* --- Ausrichtung: Tageskoepfe und Ganztagsleiste gegen die Spalten der Zeitachse --- */
  (function () {
    const heads = Array.from(document.querySelectorAll('.wk-head .dh'));
    const cols = Array.from(document.querySelectorAll('.wk .cols .col'));
    if (heads.length && heads.length === cols.length) {
      let max = 0, worst = 0;
      heads.forEach((h, i) => {
        const a = h.getBoundingClientRect(), b = cols[i].getBoundingClientRect();
        const d = Math.max(Math.abs(a.left - b.left), Math.abs(a.right - b.right));
        if (d > max) { max = d; worst = i; }
      });
      if (max > 2) add('misaligned', cols[worst], 'Tageskopf und Spalte der Zeitachse versetzt um bis zu ' + f(max) + 'px (Spalte ' + (worst + 1) + ' von ' + cols.length + ')');
    }
    const bars = document.querySelector('.wk-ad .bars');
    const colsEl = document.querySelector('.wk .cols');
    if (bars && colsEl) {
      const a = bars.getBoundingClientRect(), b = colsEl.getBoundingClientRect();
      const d = Math.max(Math.abs(a.left - b.left), Math.abs(a.right - b.right));
      if (d > 2) add('misaligned', bars, 'Ganztagsleiste und Zeitachse versetzt um ' + f(d) + 'px (Leiste ' + f(a.left) + '-' + f(a.right) + ', Zeitachse ' + f(b.left) + '-' + f(b.right) + ')');
    }
    const mh = Array.from(document.querySelectorAll('.mhead > div:not(.k)'));
    const mc = Array.from(document.querySelectorAll('.mrow:first-child .mc'));
    if (mh.length === 7 && mc.length === 7) {
      let max = 0;
      mh.forEach((h, i) => { const a = h.getBoundingClientRect(), b = mc[i].getBoundingClientRect(); max = Math.max(max, Math.abs(a.left - b.left), Math.abs(a.right - b.right)); });
      if (max > 2) add('misaligned', mh[0].parentElement, 'Monats-Wochentage und Zellen versetzt um ' + f(max) + 'px');
    }
  })();

  /* --- vom Plus-Button verdeckte Termine/Zellen --- */
  (function () {
    const fab = document.querySelector('.fab');
    if (!fab || !visible(fab)) return;
    const fr = fab.getBoundingClientRect();
    document.querySelectorAll('.ev:not(.ghost), .bar, .mc, .ag-row').forEach((e) => {
      if (!visible(e)) return;
      const r = e.getBoundingClientRect();
      const sc = e.closest('.wk-scroll, .ag-scroll');
      // Inhalt der Zeitachse bzw. der Tagesliste laesst sich am Plus-Button vorbei scrollen (Leerraum unten >= Plus-Button + Rand): kein Befund
      if (sc && (e.classList.contains('ev') || e.classList.contains('bar') || e.classList.contains('ag-row'))) { if (parseFloat(getComputedStyle(sc).paddingBottom) >= fr.height + 16) return; }
      let vr = { l: r.left, t: r.top, r: r.right, b: r.bottom };
      if (sc) { const q = sc.getBoundingClientRect(); vr = { l: Math.max(vr.l, q.left), t: Math.max(vr.t, q.top), r: Math.min(vr.r, q.right), b: Math.min(vr.b, q.bottom) }; }
      const w = vr.r - vr.l, h = vr.b - vr.t;
      if (w <= 0 || h <= 0) return;
      const iw = Math.min(vr.r, fr.right) - Math.max(vr.l, fr.left), ih = Math.min(vr.b, fr.bottom) - Math.max(vr.t, fr.top);
      if (iw > 0 && ih > 0 && (iw * ih) / (w * h) > 0.25) add('covered-by-fab', e, 'Plus-Button verdeckt ' + Math.round((iw * ih) / (w * h) * 100) + ' % des Elements');
    });
  })();

  /* --- Texte: ragen sie aus Container/Clipper? --- */
  const tw = document.createTreeWalker(scope, NodeFilter.SHOW_TEXT, null);
  let node;
  const range = document.createRange();
  while ((node = tw.nextNode())) {
    const txt = node.nodeValue;
    if (!txt || !txt.trim()) continue;
    const p = node.parentElement;
    if (!p || p.closest('script,style,textarea') || !visible(p)) continue;
    range.selectNodeContents(node);
    const tr = range.getBoundingClientRect();
    if (tr.width <= 0 || tr.height <= 0) continue;
    const pc = gcs(p);
    // naechster Clipper (inkl. p selbst)
    let clip = null;
    for (let e = p; e && e !== document.documentElement; e = e.parentElement) {
      const c = gcs(e);
      if (c.overflowX !== 'visible' || c.overflowY !== 'visible') { clip = e; break; }
    }
    const shortTxt = txt.trim().replace(/\s+/g, ' ').slice(0, 50);
    if (clip) {
      const cc = gcs(clip);
      const pb = padBox(clip);
      const clipX = cc.overflowX !== 'visible';
      const clipY = cc.overflowY === 'hidden' || cc.overflowY === 'clip';
      if (clipX && (tr.right > pb.r + 1 || tr.left < pb.l - 1)) {
        const ell = (cc.textOverflow === 'ellipsis' || pc.textOverflow === 'ellipsis');
        add(ell ? 'ellipsis' : 'text-out-x', clip === p ? p : p, `Text "${shortTxt}" [${f(tr.left)} - ${f(tr.right)}] vs Clipper ${one(clip)} [${f(pb.l)} - ${f(pb.r)}]`);
      }
      if (clipY && (tr.bottom > pb.b + 1 || tr.top < pb.t - 1)) {
        add((cc.webkitLineClamp && cc.webkitLineClamp !== 'none') ? 'ellipsis' : 'text-out-y', p, `Text "${shortTxt}" [${f(tr.top)} - ${f(tr.bottom)}] vs Clipper ${one(clip)} [${f(pb.t)} - ${f(pb.b)}]`);
      }
    } else {
      const r = p.getBoundingClientRect();
      if (pc.display !== 'inline' && (tr.right > r.right + 1 || tr.left < r.left - 1)) {
        add('text-out-box', p, `Text "${shortTxt}" [${f(tr.left)} - ${f(tr.right)}] ragt aus Box [${f(r.left)} - ${f(r.right)}]`);
      }
    }
  }
  return issues;
}
