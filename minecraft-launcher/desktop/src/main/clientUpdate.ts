// Aktualizacje klienta GlobalDLC: manifest JSON pod adresem z ustawień, pobranie jara z weryfikacją SHA-256
// i wgranie go do launchera (folder cheat/ w danych aplikacji) oraz do modów wybranego profilu.
//
// Manifest (np. client-update.json w repo):
//   { "version": "1.1", "url": "https://…/GombalBeta-1.1.jar", "sha256": "…", "size": 182516132, "notes": "…" }
// O nowej wersji decyduje SHA-256, nie numer: przebudowany klient z tym samym numerem też jest aktualizacją.

import AdmZip from 'adm-zip';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { app } from 'electron';
import type { ClientUpdateInfo, Profile } from '../shared/types';
import { findCheatJar, installCheatMod } from './cheat';
import { log } from './logger';
import { requestJson } from './net';

const MOD_PREFIX = 'GombalBeta-';
const USER_AGENT = 'GlobalDLC-Launcher/1.0';

interface Manifest {
  version: string;
  url: string;
  sha256: string;
  size?: number;
  notes?: string;
}

/** Folder, z którego launcher bierze pobranego klienta (cheat.ts przeszukuje go przy starcie gry). */
const downloadDir = () => path.join(app.getPath('userData'), 'cheat');

// Liczenie SHA-256 z ~180 MB trwa — pamiętamy wynik dla (ścieżka, rozmiar, data).
const hashCache = new Map<string, string>();

function sha256OfFile(file: string): string {
  const st = fs.statSync(file);
  const key = `${file}|${st.size}|${st.mtimeMs}`;
  const hit = hashCache.get(key);
  if (hit) return hit;
  const h = crypto.createHash('sha256');
  const fd = fs.openSync(file, 'r');
  try {
    const buf = Buffer.allocUnsafe(1 << 20);
    let n: number;
    while ((n = fs.readSync(fd, buf, 0, buf.length, null)) > 0) h.update(buf.subarray(0, n));
  } finally {
    fs.closeSync(fd);
  }
  const hex = h.digest('hex');
  hashCache.set(key, hex);
  return hex;
}

function jarVersion(file: string): string {
  try {
    const e = new AdmZip(file).getEntry('fabric.mod.json');
    if (e) return String(JSON.parse(e.getData().toString('utf8')).version ?? '');
  } catch {
    // brak/uszkodzony fabric.mod.json — wersja z nazwy pliku
  }
  return path.basename(file).replace(MOD_PREFIX, '').replace(/\.jar$/i, '');
}

async function fetchManifest(url: string): Promise<Manifest> {
  const r = await requestJson(url, { headers: { 'Cache-Control': 'no-cache' } });
  if (!r.ok) throw new Error(`HTTP ${r.status}`);
  const j = r.json ?? {};
  const sha = String(j.sha256 ?? '').toLowerCase();
  if (!j.version || !/^https:\/\//.test(String(j.url ?? '')) || !/^[0-9a-f]{64}$/.test(sha)) {
    throw new Error('manifest bez poprawnych pól version / url (https) / sha256');
  }
  return {
    version: String(j.version),
    url: String(j.url),
    sha256: sha,
    size: typeof j.size === 'number' ? j.size : undefined,
    notes: typeof j.notes === 'string' ? j.notes : undefined,
  };
}

type Target = { instanceDir: string; profile: Profile } | null;

/** Klient w modach profilu (GombalBeta-*.jar), jeśli jest. */
function profileJar(instanceDir: string): string | null {
  const mods = path.join(instanceDir, 'mods');
  if (!fs.existsSync(mods)) return null;
  const f = fs.readdirSync(mods).find((n) => n.startsWith(MOD_PREFIX) && /\.jar$/i.test(n));
  return f ? path.join(mods, f) : null;
}

/** Launcher ma nowszego klienta (np. świeży build) niż ten w modach profilu — wystarczy go wgrać. */
function localUpdate(target: Target): ClientUpdateInfo | null {
  if (!target) return null;
  const src = findCheatJar();
  if (!src) return null;
  const dst = profileJar(target.instanceDir);
  const s = fs.statSync(src);
  const d = dst ? fs.statSync(dst) : null;
  if (d && d.size === s.size && d.mtimeMs >= s.mtimeMs) return null;
  const latest = jarVersion(src);
  return {
    status: 'available',
    installed: dst ? jarVersion(dst) : undefined,
    latest,
    size: s.size,
    notes: dst ? 'nowy build klienta' : 'klienta nie ma jeszcze w profilu',
    message: `Dostępny klient ${latest}`,
  };
}

/** Najpierw manifest w sieci; gdy tam nic nowego (albo go nie ma) — nowszy klient z samego launchera. */
export async function checkClientUpdate(url: string, target: Target = null): Promise<ClientUpdateInfo> {
  const remote = await checkRemote(url);
  if (remote.status === 'available') return remote;
  return localUpdate(target) ?? remote;
}

async function checkRemote(url: string): Promise<ClientUpdateInfo> {
  if (!url.trim()) return { status: 'unknown', message: 'Nie ustawiono adresu aktualizacji klienta.' };
  try {
    const m = await fetchManifest(url.trim());
    const jar = findCheatJar();
    const installed = jar ? jarVersion(jar) : undefined;
    const same = !!jar && sha256OfFile(jar) === m.sha256;
    return {
      status: same ? 'current' : 'available',
      installed,
      latest: m.version,
      size: m.size,
      notes: m.notes,
      message: same ? `Klient ${m.version} jest aktualny` : `Dostępny klient ${m.version}`,
    };
  } catch (e) {
    return { status: 'error', message: `Nie udało się sprawdzić klienta: ${e instanceof Error ? e.message : String(e)}` };
  }
}

/**
 * Pobiera klienta z manifestu (strumieniowo, z postępem), sprawdza SHA-256 i podmienia go w launcherze.
 * Gdy gra nie działa, od razu wgrywa go też do modów profilu; inaczej zrobi to start gry.
 */
export async function downloadClientUpdate(
  url: string,
  target: { instanceDir: string; profile: Profile } | null,
  gameRunning: boolean,
  progress: (fraction: number | null) => void,
): Promise<ClientUpdateInfo> {
  const remote = await checkRemote(url);
  if (remote.status !== 'available') {
    const local = localUpdate(target);
    if (!local || !target) {
      if (remote.status === 'error') throw new Error(remote.message);
      return remote;
    }
    if (gameRunning) throw new Error('Zamknij grę, żeby podmienić klienta w modach.');
    progress(null);
    if (!installCheatMod(target.instanceDir, target.profile)) throw new Error('Nie udało się wgrać klienta do profilu.');
    progress(1);
    return {
      status: 'current',
      installed: local.latest,
      latest: local.latest,
      message: `Zainstalowano klienta ${local.latest} w profilu „${target.profile.name}” (Minecraft ${target.profile.mcVersion})`,
    };
  }
  const m = await fetchManifest(url.trim());
  const dir = downloadDir();
  fs.mkdirSync(dir, { recursive: true });
  const safeVer = m.version.replace(/[^\w.+-]/g, '_');
  const dest = path.join(dir, `${MOD_PREFIX}${safeVer}.jar`);
  const tmp = `${dest}.part`;

  log('INFO', `Pobieram klienta GlobalDLC ${m.version}`);
  const res = await fetch(m.url, { headers: { 'User-Agent': USER_AGENT } });
  if (!res.ok || !res.body) throw new Error(`Pobieranie klienta: HTTP ${res.status}`);
  const total = m.size ?? (Number(res.headers.get('content-length')) || 0);
  const hash = crypto.createHash('sha256');
  const out = fs.createWriteStream(tmp);
  let got = 0;
  let lastSent = 0;
  try {
    const reader = res.body.getReader();
    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      const chunk = Buffer.from(value);
      hash.update(chunk);
      got += chunk.length;
      if (!out.write(chunk)) await new Promise<void>((r) => out.once('drain', () => r()));
      const now = Date.now();
      if (now - lastSent > 120) {
        lastSent = now;
        progress(total > 0 ? Math.min(1, got / total) : null);
      }
    }
    await new Promise<void>((resolve, reject) => out.end((err?: Error | null) => (err ? reject(err) : resolve())));
  } catch (e) {
    out.destroy();
    fs.rmSync(tmp, { force: true });
    throw e;
  }

  const digest = hash.digest('hex');
  if (digest !== m.sha256) {
    fs.rmSync(tmp, { force: true });
    throw new Error('Pobrany klient ma złą sumę SHA-256 — przerwano, nic nie zostało podmienione.');
  }
  if (m.size !== undefined && got !== m.size) {
    fs.rmSync(tmp, { force: true });
    throw new Error('Pobrany klient ma zły rozmiar — przerwano, nic nie zostało podmienione.');
  }
  fs.renameSync(tmp, dest);
  for (const old of fs.readdirSync(dir)) {
    if (old.startsWith(MOD_PREFIX) && /\.jar$/i.test(old) && path.join(dir, old) !== dest) {
      fs.rmSync(path.join(dir, old), { force: true });
    }
  }
  // najnowsza data = ten plik wygrywa w findCheatJar z innymi lokalizacjami
  const now = new Date();
  fs.utimesSync(dest, now, now);
  log('INFO', `Zainstalowano klienta GlobalDLC ${m.version} w launcherze`);
  progress(1);

  let message = `Klient ${m.version} pobrany i dodany do launchera`;
  if (target && !gameRunning) {
    const name = installCheatMod(target.instanceDir, target.profile);
    if (name) message += ` i do modów profilu „${target.profile.name}” (Minecraft ${target.profile.mcVersion})`;
  } else if (gameRunning) {
    message += '. Do modów trafi przy następnym starcie gry';
  }
  return { status: 'current', installed: m.version, latest: m.version, size: m.size, notes: m.notes, message };
}
