// Einstiegspunkt: alle Szenarien in Brave (headless) ausfuehren.
//   node test/run.mjs [--viewport=desktop,mobile] [--theme=light,dark] [--only=teil,teil]
//                     [--out=Ordner] [--now=2026-12-09T10:20|real] [--url=Pfad-zur-html] [--list]
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { Browser, registerCleanup } from './lib/browser.mjs';
import { Tab } from './lib/tab.mjs';
import { Ctx } from './lib/ctx.mjs';
import { writeReport } from './lib/report.mjs';
import { spawn } from 'node:child_process';

const here = path.dirname(fileURLToPath(import.meta.url));

/* ------------------------------------------------------------ Argumente */
const args = Object.fromEntries(process.argv.slice(2).map((a) => {
  const m = a.match(/^--([^=]+)(?:=(.*))?$/);
  return m ? [m[1], m[2] === undefined ? true : m[2]] : [a, true];
}));
const VIEWPORTS = {
  desktop: { w: 1440, h: 1000, mobile: false, dsf: 1 },
  laptop: { w: 1280, h: 680, mobile: false, dsf: 1 },
  mobile: { w: 412, h: 915, mobile: true, dsf: 1 },
  klein: { w: 360, h: 640, mobile: true, dsf: 1 },
  schmal: { w: 800, h: 900, mobile: false, dsf: 1 },
};
const vpList = String(args.viewport || 'desktop,mobile').split(',').filter(Boolean);
const themeList = String(args.theme || 'light,dark').split(',').filter(Boolean);
const only = args.only ? String(args.only).split(',') : null;
const outDir = path.resolve(String(args.out || path.join(here, 'out')));
const htmlPath = path.resolve(String(args.url || path.join(here, '..', 'index.html')));
const url = /^https?:|^file:/.test(String(args.url || '')) ? String(args.url) : pathToFileURL(htmlPath).href;
let nowMs = null;
if (args.now !== 'real') {
  const d = new Date(String(args.now && args.now !== true ? args.now : '2026-12-09T10:20:00'));
  if (isNaN(d.getTime())) { console.error('Ungueltiges --now'); process.exit(2); }
  nowMs = d.getTime();
}

/* ------------------------------------------------------------ Szenarien laden */
const scDir = path.join(here, 'scenarios');
const files = fs.readdirSync(scDir).filter((f) => f.endsWith('.mjs')).sort();
let scenarios = [];
for (const f of files) {
  const mod = await import(pathToFileURL(path.join(scDir, f)).href);
  const list = mod.scenarios || (mod.default ? [mod.default] : []);
  for (const s of list) scenarios.push({ ...s, file: f });
}
if (only) scenarios = scenarios.filter((s) => only.some((o) => s.name.includes(o) || s.file.includes(o)));
if (args.list) { scenarios.forEach((s) => console.log(s.name.padEnd(28), '-', s.title || '')); process.exit(0); }
if (!scenarios.length) { console.error('Keine Szenarien gefunden.'); process.exit(2); }
if (!fs.existsSync(htmlPath) && !/^https?:|^file:/.test(String(args.url || ''))) { console.error('HTML nicht gefunden: ' + htmlPath); process.exit(2); }

fs.mkdirSync(outDir, { recursive: true });
if (!args['keep-old']) for (const f of fs.readdirSync(outDir)) if (/\.(png|json|md|html)$/.test(f) && !/^(BEFUNDE|README)/.test(f)) fs.rmSync(path.join(outDir, f), { force: true });

/* ------------------------------------------------------------ Parallelmodus */
if (args.parallel && !args.tag) {
  const t00 = Date.now();
  const combos = [];
  vpList.forEach((v) => themeList.forEach((th) => combos.push([v, th])));
  const pass = process.argv.slice(2).filter((a) => !/^--(viewport|theme|parallel|tag|keep-old)/.test(a));
  console.log('Parallelmodus: ' + combos.length + ' Brave-Instanzen (' + combos.map((c) => c.join('/')).join(', ') + ')');
  await Promise.all(combos.map(([v, th]) => new Promise((res) => {
    const c = spawn(process.execPath, [fileURLToPath(import.meta.url), '--viewport=' + v, '--theme=' + th, '--tag=' + v + '-' + th, '--keep-old', ...pass], { stdio: ['ignore', 'pipe', 'pipe'] });
    c.stdout.on('data', (d) => process.stdout.write(d));
    c.stderr.on('data', (d) => process.stderr.write(d));
    c.on('close', res);
  })));
  const merged = { shots: [], layout: [], expects: [], notes: [], console: [], errors: [] };
  for (const [v, th] of combos) {
    const f = path.join(outDir, 'ergebnis-' + v + '-' + th + '.json');
    if (!fs.existsSync(f)) { merged.errors.push({ vp: v, theme: th, scenario: '(Kindprozess)', message: 'keine Ergebnisdatei - Lauf abgebrochen?' }); continue; }
    const s = JSON.parse(fs.readFileSync(f, 'utf8'));
    for (const k of Object.keys(merged)) merged[k].push(...(s[k] || []));
    fs.rmSync(f, { force: true });
  }
  process.exit(writeReport(merged, outDir, t00, scenarios.length));
}

/* ------------------------------------------------------------ Lauf */
const sink = { shots: [], layout: [], expects: [], notes: [], console: [], errors: [] };
const t0 = Date.now();
const browser = new Browser();
registerCleanup(browser);
try {
  console.log(`Starte Brave ... (${scenarios.length} Szenarien x ${vpList.length} Viewports x ${themeList.length} Themes)`);
  const cdp = await browser.launch();
  const tab = new Tab(cdp);
  await tab.init();
  await tab.setFixedNow(nowMs);
  for (const vpName of vpList) {
    const vp = VIEWPORTS[vpName];
    if (!vp) { console.error('Unbekannter Viewport: ' + vpName); continue; }
    await tab.setViewport(vp);
    for (const theme of themeList) {
      await tab.setColorScheme(theme);
      for (const sc of scenarios) {
        if (sc.viewports && !sc.viewports.includes(vpName)) continue;
        if (sc.themes && !sc.themes.includes(theme)) continue;
        const t = new Ctx({ tab, url, outDir, vpName, theme, scenario: sc.name, sink });
        tab.consoleLog = [];
        const nExp = sink.expects.length;
        process.stdout.write(`[${vpName}/${theme}] ${sc.name} ... `);
        try {
          await tab.setFixedNow(sc.now ? new Date(sc.now).getTime() : nowMs);
          await t.fresh();
          await sc.run(t);
        } catch (e) {
          sink.errors.push({ vp: vpName, theme, scenario: sc.name, message: String(e && e.message || e) });
          try { await t.shot('FEHLER'); } catch (e2) { /* egal */ }
          process.stdout.write('FEHLER: ' + String(e && e.message || e).slice(0, 140) + '\n');
          continue;
        }
        for (const c of tab.consoleLog) sink.console.push({ vp: vpName, theme, scenario: sc.name, ...c });
        const exps = sink.expects.slice(nExp);
        const bad = exps.filter((x) => !x.ok).length;
        process.stdout.write((bad ? `${bad} von ${exps.length} Pruefungen FEHLGESCHLAGEN` : `${exps.length} Pruefungen ok`) + (tab.consoleLog.length ? `, ${tab.consoleLog.length} Konsolenmeldungen` : '') + '\n');
      }
    }
  }
} finally {
  await browser.kill();
}

/* ------------------------------------------------------------ Ausgabe schreiben */
function finish(sink) {
  const code = writeReport(sink, outDir, t0, scenarios.length);
  process.exit(code);
}
if (args.tag) {
  // Kindprozess im Parallelmodus: nur Rohdaten ablegen
  fs.writeFileSync(path.join(outDir, 'ergebnis-' + args.tag + '.json'), JSON.stringify(sink), 'utf8');
  process.exit(0);
}
finish(sink);
