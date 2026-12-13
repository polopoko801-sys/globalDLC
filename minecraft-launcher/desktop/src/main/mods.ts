import AdmZip from 'adm-zip';
import fs from 'node:fs';
import path from 'node:path';
import type { ModInfo } from '../shared/types';

const modsDir = (instanceDir: string) => path.join(instanceDir, 'mods');
const JAR_RE = /\.jar(\.disabled)?$/i;

function safeName(file: string): string {
  if (path.basename(file) !== file || !JAR_RE.test(file)) throw new Error(`Niedozwolona nazwa pliku: ${file}`);
  return file;
}

const ICON_MAX_BYTES = 512 * 1024;

/**
 * Ikona z pola `icon` w fabric.mod.json: ścieżka albo mapa { rozmiar: ścieżka }
 * (bierzemy największą do 256 px). Zwraca data URL albo undefined.
 */
function readIcon(zip: AdmZip, icon: unknown): string | undefined {
  let p: string | undefined;
  if (typeof icon === 'string') p = icon;
  else if (icon && typeof icon === 'object') {
    const sizes = Object.entries(icon as Record<string, unknown>)
      .filter(([, v]) => typeof v === 'string')
      .map(([k, v]) => [parseInt(k, 10) || 0, v as string] as const)
      .sort((a, b) => a[0] - b[0]);
    p = (sizes.filter(([s]) => s <= 256).pop() ?? sizes[0])?.[1];
  }
  if (!p) return undefined;
  const e = zip.getEntry(p.replace(/^\/+/, ''));
  if (!e || e.header.size > ICON_MAX_BYTES) return undefined;
  const ext = path.extname(p).toLowerCase();
  const mime = ext === '.jpg' || ext === '.jpeg' ? 'image/jpeg' : ext === '.gif' ? 'image/gif' : 'image/png';
  return `data:${mime};base64,${e.getData().toString('base64')}`;
}

/** Czyta fabric.mod.json z jara; przy błędzie zostaje nazwa pliku. */
function readMod(full: string, file: string): ModInfo {
  const enabled = !/\.disabled$/i.test(file);
  const fallbackId = file.replace(/\.jar(\.disabled)?$/i, '');
  const info: ModInfo = {
    file,
    enabled,
    id: fallbackId,
    name: fallbackId,
    version: '',
    description: '',
    authors: [],
    sizeKb: Math.round(fs.statSync(full).size / 1024),
  };
  try {
    const zip = new AdmZip(full);
    const entry = zip.getEntry('fabric.mod.json');
    if (entry) {
      const j = JSON.parse(entry.getData().toString('utf8'));
      info.id = j.id ?? info.id;
      info.name = j.name ?? info.id;
      info.version = String(j.version ?? '');
      info.description = j.description ?? '';
      info.authors = (j.authors ?? [])
        .map((a: unknown) => (typeof a === 'string' ? a : (a as { name?: string }).name ?? ''))
        .filter(Boolean);
      info.icon = readIcon(zip, j.icon);
    }
  } catch {
    // Uszkodzony lub nie-Fabric jar — zostawiamy dane z nazwy pliku.
  }
  return info;
}

/**
 * Cache metadanych jarów: otwieranie każdego jara przez AdmZip przy każdym wejściu
 * w „Mody” było głównym źródłem opóźnienia. Klucz = ścieżka bez „.disabled”, więc
 * włączenie/wyłączenie moda (zmiana nazwy) nie wymusza ponownego czytania jara.
 */
const modCache = new Map<string, { size: number; mtimeMs: number; info: ModInfo }>();

function readModCached(dir: string, file: string): ModInfo {
  const full = path.join(dir, file);
  const key = path.join(dir, file.replace(/\.disabled$/i, '')).toLowerCase();
  const st = fs.statSync(full);
  const hit = modCache.get(key);
  const enabled = !/\.disabled$/i.test(file);
  if (hit && hit.size === st.size && hit.mtimeMs === st.mtimeMs) return { ...hit.info, file, enabled };
  const info = readMod(full, file);
  modCache.set(key, { size: st.size, mtimeMs: st.mtimeMs, info });
  return info;
}

export function listMods(instanceDir: string): ModInfo[] {
  const dir = modsDir(instanceDir);
  if (!fs.existsSync(dir)) return [];
  return fs
    .readdirSync(dir)
    .filter((f) => JAR_RE.test(f))
    .map((f) => readModCached(dir, f))
    .sort((a, b) => a.name.localeCompare(b.name, 'pl'));
}

export function setModEnabled(instanceDir: string, file: string, enabled: boolean): void {
  const dir = modsDir(instanceDir);
  const name = safeName(file);
  const from = path.join(dir, name);
  const base = name.replace(/\.disabled$/i, '');
  const to = path.join(dir, enabled ? base : `${base}.disabled`);
  if (from !== to) fs.renameSync(from, to);
}

export function addMods(instanceDir: string, sources: string[]): number {
  const dir = modsDir(instanceDir);
  fs.mkdirSync(dir, { recursive: true });
  let added = 0;
  for (const src of sources) {
    if (!/\.jar$/i.test(src) || !fs.existsSync(src)) continue;
    fs.copyFileSync(src, path.join(dir, path.basename(src)));
    added++;
  }
  return added;
}

export function removeMod(instanceDir: string, file: string): void {
  fs.rmSync(path.join(modsDir(instanceDir), safeName(file)), { force: true });
}

export function modsFolder(instanceDir: string): string {
  const dir = modsDir(instanceDir);
  fs.mkdirSync(dir, { recursive: true });
  return dir;
}
