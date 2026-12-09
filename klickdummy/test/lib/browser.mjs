// Browser-Start und CDP-Anbindung (Chrome DevTools Protocol) fuer Brave/Chromium.
// Keine externen Pakete. Benoetigt Node 22+ (globales WebSocket und fetch).
import { spawn, execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import os from 'node:os';

export const BRAVE_EXE = process.env.BRAVE_EXE ||
  'C:\\Program Files\\BraveSoftware\\Brave-Browser\\Application\\brave.exe';

const DEFAULT_PROFILE_ROOT = 'C:\\Users\\rel\\AppData\\Local\\Temp\\claude\\s\\344858455886\\scratchpad';

export function profileRoot() {
  if (process.env.KD_PROFILE_ROOT) return process.env.KD_PROFILE_ROOT;
  if (fs.existsSync(DEFAULT_PROFILE_ROOT)) return DEFAULT_PROFILE_ROOT;
  return os.tmpdir();
}

export const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

/* ---------------------------------------------------------------- CDP */
export class CDP {
  constructor(wsUrl) {
    this.wsUrl = wsUrl;
    this.id = 0;
    this.pending = new Map();
    this.handlers = new Map();
  }
  open() {
    return new Promise((resolve, reject) => {
      const ws = new WebSocket(this.wsUrl);
      this.ws = ws;
      ws.addEventListener('open', () => resolve());
      ws.addEventListener('error', (e) => reject(new Error('WebSocket-Fehler: ' + (e.message || e))));
      ws.addEventListener('message', (ev) => {
        const msg = JSON.parse(typeof ev.data === 'string' ? ev.data : Buffer.from(ev.data).toString());
        if (msg.id && this.pending.has(msg.id)) {
          const { res, rej, method } = this.pending.get(msg.id);
          this.pending.delete(msg.id);
          if (msg.error) rej(new Error(method + ': ' + msg.error.message));
          else res(msg.result);
        } else if (msg.method) {
          const hs = this.handlers.get(msg.method) || [];
          hs.forEach((h) => { try { h(msg.params); } catch (e) { /* Handlerfehler ignorieren */ } });
        }
      });
      ws.addEventListener('close', () => {
        this.pending.forEach(({ rej }) => rej(new Error('CDP-Verbindung geschlossen')));
        this.pending.clear();
      });
    });
  }
  send(method, params = {}) {
    const id = ++this.id;
    return new Promise((res, rej) => {
      this.pending.set(id, { res, rej, method });
      this.ws.send(JSON.stringify({ id, method, params }));
    });
  }
  on(method, fn) {
    if (!this.handlers.has(method)) this.handlers.set(method, []);
    this.handlers.get(method).push(fn);
  }
  close() { try { this.ws.close(); } catch (e) { /* egal */ } }
}

/* ---------------------------------------------------------------- Browser */
export class Browser {
  constructor() { this.child = null; this.profileDir = null; this.port = 0; this.killed = false; }

  async launch() {
    if (!fs.existsSync(BRAVE_EXE)) throw new Error('Brave nicht gefunden: ' + BRAVE_EXE + ' (Umgebungsvariable BRAVE_EXE setzen)');
    const root = profileRoot();
    fs.mkdirSync(root, { recursive: true });
    this.profileDir = fs.mkdtempSync(path.join(root, 'kd-profile-'));
    const args = [
      '--headless=new',
      '--remote-debugging-port=0',
      '--remote-allow-origins=*',
      '--user-data-dir=' + this.profileDir,
      '--no-first-run',
      '--no-default-browser-check',
      '--disable-extensions',
      '--disable-sync',
      '--disable-background-networking',
      '--disable-component-update',
      '--disable-default-apps',
      '--disable-features=Translate,BraveRewards,BraveWallet',
      '--window-size=1440,1000',
      'about:blank',
    ];
    this.child = spawn(BRAVE_EXE, args, { stdio: 'ignore', windowsHide: true, detached: false });
    this.child.on('error', (e) => { this.spawnError = e; });
    // Port aus DevToolsActivePort lesen
    const portFile = path.join(this.profileDir, 'DevToolsActivePort');
    const t0 = Date.now();
    while (Date.now() - t0 < 20000) {
      if (this.spawnError) throw this.spawnError;
      if (fs.existsSync(portFile)) {
        const txt = fs.readFileSync(portFile, 'utf8').split(/\r?\n/);
        if (txt[0] && /^\d+$/.test(txt[0])) { this.port = +txt[0]; break; }
      }
      await sleep(100);
    }
    if (!this.port) throw new Error('Brave hat keinen Debug-Port geoeffnet');
    // Seiten-Target suchen
    let target = null;
    for (let i = 0; i < 50 && !target; i++) {
      try {
        const list = await (await fetch(`http://127.0.0.1:${this.port}/json/list`)).json();
        target = list.find((x) => x.type === 'page');
      } catch (e) { /* noch nicht bereit */ }
      if (!target) await sleep(100);
    }
    if (!target) throw new Error('Kein Seiten-Target gefunden');
    this.cdp = new CDP(target.webSocketDebuggerUrl);
    await this.cdp.open();
    return this.cdp;
  }

  /** Beendet nur den von uns gestarteten Browser (Prozessbaum) und loescht das Profil. */
  async kill() {
    if (this.killed) return;
    this.killed = true;
    try { this.cdp && this.cdp.close(); } catch (e) { /* egal */ }
    const pid = this.child && this.child.pid;
    if (pid) {
      try {
        if (process.platform === 'win32') execFileSync('taskkill', ['/PID', String(pid), '/T', '/F'], { stdio: 'ignore' });
        else process.kill(pid, 'SIGKILL');
      } catch (e) { /* Prozess evtl. schon weg */ }
    }
    // Nachzuegler mit unserem Profilordner in der Kommandozeile beenden (nur dieser Ordner!)
    if (process.platform === 'win32' && this.profileDir) {
      try {
        const needle = this.profileDir.replace(/'/g, "''");
        execFileSync('powershell', ['-NoProfile', '-NonInteractive', '-Command',
          `Get-CimInstance Win32_Process | Where-Object { $_.CommandLine -like '*${needle}*' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }`],
          { stdio: 'ignore', timeout: 20000 });
      } catch (e) { /* egal */ }
    }
    await sleep(400);
    if (this.profileDir) {
      try { fs.rmSync(this.profileDir, { recursive: true, force: true, maxRetries: 5, retryDelay: 300 }); } catch (e) { /* egal */ }
    }
  }
}

/* Sicherheitsnetz: bei Abbruch (Strg+C, Fehler) den Browser trotzdem beenden. */
const live = new Set();
export function registerCleanup(b) { live.add(b); }
function killAllSync() {
  for (const b of live) {
    try {
      const pid = b.child && b.child.pid;
      if (pid && process.platform === 'win32') execFileSync('taskkill', ['/PID', String(pid), '/T', '/F'], { stdio: 'ignore' });
    } catch (e) { /* egal */ }
  }
}
process.on('exit', killAllSync);
process.on('SIGINT', () => { killAllSync(); process.exit(130); });
process.on('SIGTERM', () => { killAllSync(); process.exit(143); });
process.on('uncaughtException', (e) => { console.error(e); killAllSync(); process.exit(1); });
process.on('unhandledRejection', (e) => { console.error(e); killAllSync(); process.exit(1); });
