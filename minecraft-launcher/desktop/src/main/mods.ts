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
    const entry = new AdmZip(full).getEntry('fabric.mod.json');
    if (entry) {
      const j = JSON.parse(entry.getData().toString('utf8'));
      info.id = j.id ?? info.id;
      info.name = j.name ?? info.id;
      info.version = String(j.version ?? '');
      info.description = j.description ?? '';
      info.authors = (j.authors ?? [])
        .map((a: unknown) => (typeof a === 'string' ? a : (a as { name?: string }).name ?? ''))
        .filter(Boolean);
    }
  } catch {
    // Uszkodzony lub nie-Fabric jar — zostawiamy dane z nazwy pliku.
  }
  return info;
}

export function listMods(instanceDir: string): ModInfo[] {
  const dir = modsDir(instanceDir);
  if (!fs.existsSync(dir)) return [];
  return fs
    .readdirSync(dir)
    .filter((f) => JAR_RE.test(f))
    .map((f) => readMod(path.join(dir, f), f))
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
