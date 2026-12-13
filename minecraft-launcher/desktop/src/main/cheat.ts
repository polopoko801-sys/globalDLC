// Klient GlobalDLC w profilu: jar wrzucany do mods/ przed każdym startem gry.

import AdmZip from 'adm-zip';
import fs from 'node:fs';
import path from 'node:path';
import { app } from 'electron';
import type { Profile } from '../shared/types';
import { log } from './logger';
import { downloadFile } from './net';

const MOD_PREFIX = 'GombalBeta-';
const MIN_MC = [1, 21, 11];

/** Klient kompilowany przeciwko Fabric API (modImplementation) i go nie bundluje — trzeba je dołożyć do mods/. */
const FABRIC_API_VERSION = '0.141.3+1.21.11';
const FABRIC_API_NAME = `fabric-api-${FABRIC_API_VERSION}.jar`;
const FABRIC_API_URL = `https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/${encodeURIComponent(FABRIC_API_VERSION)}/${FABRIC_API_NAME}`;
const FABRIC_API_SIZE = 2412693;

/** Pobiera Fabric API do `mods/` profilu (raz — kolejne starty używają pliku z dysku). */
export async function ensureFabricApi(instanceDir: string): Promise<void> {
  const mods = path.join(instanceDir, 'mods');
  fs.mkdirSync(mods, { recursive: true });
  for (const old of fs.readdirSync(mods)) {
    if (/^fabric-api-.*\.jar$/i.test(old) && old !== FABRIC_API_NAME) {
      fs.rmSync(path.join(mods, old), { force: true });
      log('INFO', `Usunąłem starsze Fabric API: ${old}`);
    }
  }
  const dst = path.join(mods, FABRIC_API_NAME);
  if (!fs.existsSync(dst)) log('INFO', `Pobieram Fabric API ${FABRIC_API_VERSION}`);
  await downloadFile(FABRIC_API_URL, dst, { size: FABRIC_API_SIZE });
}

/** Gdzie szukać jara klienta: paczka (resources), folder launchera i build moda w repo. */
function searchDirs(): string[] {
  const dirs = [
    path.join(process.resourcesPath, 'cheat'),
    path.join(app.getAppPath(), 'cheat'),
    path.join(app.getPath('userData'), 'cheat'),
    path.join(app.getAppPath(), '..', '..', 'build', 'libs'),
  ];
  return [...new Set(dirs.map((d) => path.resolve(d)))];
}

/** Prawdziwy jar klienta (bez -sources i bez wyłączonych). */
function isCheatJar(file: string): boolean {
  return file.startsWith(MOD_PREFIX) && /\.jar$/i.test(file) && !/-sources\.jar$/i.test(file);
}

/**
 * Czy jar jest gotowym buildem: gradle przez chwilę zapisuje w build/libs jar jeszcze bez przemapowania nazw
 * (access widener w przestrzeni „named”) - Fabric wywala się na nim przy starcie. Taki plik (albo świeżo
 * zmieniony, jeszcze zapisywany) pomijamy. Wynik zapamiętany po rozmiarze i dacie, bo jar ma ~180 MB.
 */
const usableCache = new Map<string, boolean>();
function isUsableJar(file: string, st: fs.Stats): boolean {
  if (Date.now() - st.mtimeMs < 20_000) return false;
  const key = `${file}|${st.size}|${st.mtimeMs}`;
  const known = usableCache.get(key);
  if (known !== undefined) return known;
  let ok = false;
  try {
    const zip = new AdmZip(file);
    const aw = zip.getEntries().find((e) => /\.(accesswidener|classtweaker)$/i.test(e.entryName) && !e.entryName.includes('/'));
    ok = !aw || !/\bnamed\b/.test(aw.getData().toString('utf8').split('\n')[0] ?? '');
    if (!zip.getEntry('fabric.mod.json')) ok = false;
  } catch {
    ok = false;
  }
  usableCache.set(key, ok);
  if (!ok) log('WARN', `Pomijam niegotowy jar klienta (w trakcie budowania albo bez przemapowania): ${file}`);
  return ok;
}

export function findCheatJar(): string | null {
  const found: { file: string; mtime: number }[] = [];
  for (const dir of searchDirs()) {
    let names: string[] = [];
    try {
      names = fs.readdirSync(dir);
    } catch {
      continue;
    }
    for (const name of names) {
      if (!isCheatJar(name)) continue;
      const full = path.join(dir, name);
      try {
        const st = fs.statSync(full);
        if (isUsableJar(full, st)) found.push({ file: full, mtime: st.mtimeMs });
      } catch {
        // pomijam plik, którego nie da się odczytać
      }
    }
  }
  found.sort((a, b) => b.mtime - a.mtime);
  return found[0]?.file ?? null;
}

function mcParts(v: string): number[] {
  return v.split(/[.\-+]/).slice(0, 3).map((x) => parseInt(x, 10) || 0);
}

/** Klient wymaga Minecrafta ${MIN_MC} albo nowszego. */
export function mcSupported(mc: string): boolean {
  const have = mcParts(mc);
  for (let i = 0; i < MIN_MC.length; i++) {
    const d = (have[i] ?? 0) - MIN_MC[i];
    if (d !== 0) return d > 0;
  }
  return true;
}

/**
 * Wgrywa klienta do `mods/` profilu: usuwa starsze wersje, włącza plik,
 * pomija kopiowanie, jeśli identyczny już jest.
 * Zwraca nazwę pliku albo null, gdy klienta nie ma / wersja MC nie pasuje.
 */
export function installCheatMod(instanceDir: string, profile: Profile): string | null {
  if (!mcSupported(profile.mcVersion)) {
    log('WARN', `Klient GlobalDLC wymaga Minecrafta ${MIN_MC.join('.')}+ — pomijam dla ${profile.mcVersion}`);
    return null;
  }
  const src = findCheatJar();
  if (!src) {
    log('WARN', `Nie znalazłem klienta GlobalDLC (${MOD_PREFIX}*.jar)`);
    return null;
  }

  const mods = path.join(instanceDir, 'mods');
  fs.mkdirSync(mods, { recursive: true });
  const name = path.basename(src);

  for (const old of fs.readdirSync(mods)) {
    if (!old.startsWith(MOD_PREFIX) || old === name) continue;
    fs.rmSync(path.join(mods, old), { force: true });
    log('INFO', `Usunąłem starszą wersję klienta: ${old}`);
  }

  const dst = path.join(mods, name);
  // nowy build moda może mieć ten sam rozmiar — porównuj też datę, żeby zawsze wgrać najnowszy
  const srcStat = fs.statSync(src);
  const dstStat = fs.existsSync(dst) ? fs.statSync(dst) : null;
  const same = !!dstStat && dstStat.size === srcStat.size && dstStat.mtimeMs >= srcStat.mtimeMs;
  if (!same) {
    fs.copyFileSync(src, dst);
    log('INFO', `Wgrałem klienta GlobalDLC do mods/: ${name}`);
  }
  // Klient musi być włączony — zdejmij blokadę, jeśli ktoś go wyłączył.
  fs.rmSync(`${dst}.disabled`, { force: true });
  return name;
}
