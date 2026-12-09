// Auswertung und Ausgabe (ergebnis.md, ergebnis.json, uebersicht.html)
import fs from 'node:fs';
import path from 'node:path';

export function writeReport(sink, outDir, t0, nScenarios) {
const SEVERE = new Set(['doc-scrollbar', 'scrollbar-v', 'scrollbar-h', 'text-out-x', 'text-out-y', 'text-out-box', 'out-of-phone', 'out-of-viewport', 'clipped', 'doc-scroll-x', 'misaligned']);
const groups = new Map();
for (const i of sink.layout) {
  const k = i.type + ' | ' + i.sel;
  if (!groups.has(k)) groups.set(k, { ...i, n: 0, where: [] });
  const g = groups.get(k); g.n++;
  if (g.where.length < 3) g.where.push(`${i.shot || i.label}`);
}
const gl = Array.from(groups.values()).sort((a, b) => (SEVERE.has(b.type) ? 1 : 0) - (SEVERE.has(a.type) ? 1 : 0) || a.type.localeCompare(b.type));
const failedAll = sink.expects.filter((x) => !x.ok);
const fg = new Map();
failedAll.forEach((x) => { const k = x.scenario + '|' + x.desc; if (!fg.has(k)) fg.set(k, { ...x, where: [] }); fg.get(k).where.push((x.vp || '?') + '-' + (x.theme || '?') + (x.detail ? ' [' + String(x.detail).slice(0, 100) + ']' : '')); });
const failed = Array.from(fg.values());
const lines = [];
lines.push(`# Testergebnis (${new Date().toISOString()})`);
lines.push(`Dauer ${(Date.now() - t0) / 1000 | 0}s, Szenarien ${nScenarios}, Pruefungen ${sink.expects.length} (fehlgeschlagen ${failedAll.length}, verschiedene ${failed.length}), Screenshots ${sink.shots.length}`);
lines.push(`Szenariofehler: ${sink.errors.length}, Konsolenmeldungen: ${sink.console.length}, Layout-Befunde (gruppiert): ${gl.length}`);
lines.push('');
if (sink.errors.length) { lines.push('## Szenariofehler (Skript oder Seite abgebrochen)'); sink.errors.forEach((e) => lines.push(`- [${e.vp}/${e.theme}] ${e.scenario}: ${e.message}`)); lines.push(''); }
if (failed.length) { lines.push('## Fehlgeschlagene Pruefungen'); failed.forEach((x) => lines.push(`- ${x.scenario}: ${x.desc} | ${x.where.length}x: ${x.where.join('; ')}`)); lines.push(''); }
if (sink.console.length) {
  lines.push('## Konsole / Exceptions');
  const seen = new Set();
  sink.console.forEach((c) => { const k = c.kind + c.text; if (seen.has(k)) return; seen.add(k); lines.push(`- [${c.vp}/${c.theme}] ${c.scenario}: ${c.kind}: ${c.text}`); });
  lines.push('');
}
if (gl.length) {
  lines.push('## Layout-Befunde (gruppiert nach Typ und Selektor; "!" = schwerwiegender Typ)');
  gl.forEach((g) => lines.push(`- ${SEVERE.has(g.type) ? '!' : ' '} ${g.type} | ${g.sel} | ${g.w}x${g.h} | ${g.n}x | ${g.detail.slice(0, 160)} | ${g.where.join(', ')}`));
  lines.push('');
}
lines.push('## Notizen');
{ const seenN = new Map(); sink.notes.forEach((n) => { const k = n.scenario + '|' + n.text; if (!seenN.has(k)) seenN.set(k, { n, vps: [] }); seenN.get(k).vps.push((n.vp || '?') + '-' + (n.theme || '?')); }); seenN.forEach((v) => lines.push(`- ${v.n.scenario} (${v.vps.length > 3 ? v.vps.length + ' Laeufe' : v.vps.join(',')}): ${v.n.text}`)); }
fs.writeFileSync(path.join(outDir, 'ergebnis.md'), lines.join('\n'), 'utf8');
fs.writeFileSync(path.join(outDir, 'ergebnis.json'), JSON.stringify(sink, null, 1), 'utf8');

/* einfache Uebersichtsseite */
const html = ['<!DOCTYPE html><meta charset="utf-8"><title>Screenshots</title><style>body{font:12px sans-serif;background:#222;color:#eee}figure{display:inline-block;margin:6px;vertical-align:top}img{max-height:520px;display:block}</style>'];
sink.shots.forEach((s) => html.push(`<figure><img src="${s.file}"><figcaption>${s.file}</figcaption></figure>`));
fs.writeFileSync(path.join(outDir, 'uebersicht.html'), html.join('\n'), 'utf8');

console.log('\n' + lines.slice(0, 2).join('\n'));
console.log(`Szenariofehler ${sink.errors.length}, Konsole ${sink.console.length}, Layout-Gruppen ${gl.length} (davon schwerwiegend ${gl.filter((g) => SEVERE.has(g.type)).length})`);
if (failed.length) { console.log('\nFehlgeschlagene Pruefungen:'); failed.slice(0, 80).forEach((x) => console.log(` - ${x.scenario}: ${x.desc} (${x.where.length}x: ${x.where.map((w) => w.split(' [')[0]).join(', ')})`)); }
if (sink.console.length) { console.log('\nKonsole:'); const seen = new Set(); sink.console.forEach((c) => { const k = c.kind + c.text; if (seen.has(k)) return; seen.add(k); console.log(` - ${c.scenario}: ${c.kind}: ${c.text}`); }); }
if (gl.length) { console.log('\nLayout (schwerwiegend):'); gl.filter((g) => SEVERE.has(g.type)).slice(0, 40).forEach((g) => console.log(` - ${g.type} | ${g.sel} | ${g.w}x${g.h} | ${g.n}x | ${g.detail.slice(0, 120)}`)); }
console.log(`\nAusgabe: ${outDir}  (ergebnis.md, ergebnis.json, uebersicht.html, *.png)`);
return failed.length || sink.errors.length || sink.console.length || gl.some((g) => SEVERE.has(g.type)) ? 1 : 0;

}
