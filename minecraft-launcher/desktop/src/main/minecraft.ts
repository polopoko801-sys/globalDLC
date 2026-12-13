// Manifest Mojang, pliki wersji, profil Fabric, pobieranie klienta/bibliotek/zasobów i natywów.

import AdmZip from 'adm-zip';
import fs from 'node:fs';
import path from 'node:path';
import type { Loader } from '../shared/types';
import { downloadFile, fetchJson, pool } from './net';
import { log } from './logger';

const MANIFEST_URL = 'https://piston-meta.mojang.com/mc/game/version_manifest_v2.json';
const ASSET_URL = 'https://resources.download.minecraft.net/';
const FABRIC_META = 'https://meta.fabricmc.net/v2';

export interface Rule {
  action: 'allow' | 'disallow';
  os?: { name?: string; arch?: string };
  features?: Record<string, boolean>;
}

export interface Artifact {
  path: string;
  sha1: string;
  size: number;
  url: string;
}

export interface Library {
  name: string;
  /** Biblioteki Fabric podają bazowy URL Mavena, sha1 i rozmiar, bez `downloads`. */
  url?: string;
  sha1?: string;
  size?: number;
  downloads?: { artifact?: Artifact; classifiers?: Record<string, Artifact> };
  rules?: Rule[];
  natives?: Record<string, string>;
  extract?: { exclude?: string[] };
}

export interface VersionJson {
  id: string;
  inheritsFrom?: string;
  mainClass: string;
  type?: string;
  assetIndex?: { id: string; sha1: string; size: number; url: string };
  assets?: string;
  downloads?: { client?: { sha1: string; size: number; url: string } };
  libraries: Library[];
  arguments?: { game?: unknown[]; jvm?: unknown[] };
  minecraftArguments?: string;
  javaVersion?: { component: string; majorVersion: number };
}

export interface LibFile {
  url: string;
  dest: string;
  sha1?: string;
  size?: number;
}

export interface NativeJar {
  jar: string;
  exclude: string[];
}

export interface PreparedVersion {
  version: VersionJson;
  clientJar: string;
  classpath: string[];
  nativesDir: string;
  javaMajor: number;
}

export type Report = (stage: string, fraction: number | null) => void;

// ---------------------------------------------------------------- reguły

function ruleMatches(rule: Rule, features: Record<string, boolean>): boolean {
  if (rule.os) {
    if (rule.os.name && rule.os.name !== 'windows') return false;
    if (rule.os.arch === 'x86') return false;
  }
  if (rule.features) {
    for (const [key, want] of Object.entries(rule.features)) {
      if ((features[key] ?? false) !== want) return false;
    }
  }
  return true;
}

/** Reguły Mojanga: ostatnia pasująca wygrywa; brak pasującej przy niepustej liście = odrzucone. */
export function rulesAllow(rules: Rule[] | undefined, features: Record<string, boolean> = {}): boolean {
  if (!rules || rules.length === 0) return true;
  let allowed = false;
  for (const r of rules) {
    if (ruleMatches(r, features)) allowed = r.action === 'allow';
  }
  return allowed;
}

// ---------------------------------------------------------------- manifest

let manifestCache: { at: number; data: any } | null = null;

async function manifest(): Promise<any> {
  if (manifestCache && Date.now() - manifestCache.at < 10 * 60_000) return manifestCache.data;
  const data = await fetchJson(MANIFEST_URL);
  manifestCache = { at: Date.now(), data };
  return data;
}

export interface VersionListsRaw {
  release: string[];
  snapshot: string[];
  fabric: string[];
  latest: string;
}

export async function listVersions(): Promise<VersionListsRaw> {
  const m = await manifest();
  const release = m.versions.filter((v: any) => v.type === 'release').map((v: any) => v.id as string);
  const snapshot = m.versions
    .filter((v: any) => v.type === 'snapshot')
    .slice(0, 200)
    .map((v: any) => v.id as string);
  let fabric: string[] = [];
  try {
    const games = await fetchJson<any[]>(`${FABRIC_META}/versions/game`);
    fabric = games.filter((g) => g.stable).map((g) => g.version as string);
  } catch (e) {
    log('WARN', `Nie udało się pobrać listy wersji Fabric: ${String(e)}`);
  }
  return { release, snapshot, fabric, latest: m.latest.release as string };
}

// ---------------------------------------------------------------- pliki wersji

const versionDir = (root: string, id: string) => path.join(root, 'versions', id);

function readVersion(root: string, id: string): VersionJson {
  const file = path.join(versionDir(root, id), `${id}.json`);
  return JSON.parse(fs.readFileSync(file, 'utf8')) as VersionJson;
}

/** Pobiera JSON wersji bazowej z manifestu Mojanga (jeśli brak lokalnie). */
export async function loadBaseVersion(root: string, id: string): Promise<VersionJson> {
  const file = path.join(versionDir(root, id), `${id}.json`);
  if (!fs.existsSync(file)) {
    const m = await manifest();
    const entry = m.versions.find((v: any) => v.id === id);
    if (!entry) throw new Error(`Wersji ${id} nie ma w manifeście Mojang.`);
    const json = await fetchJson(entry.url);
    fs.mkdirSync(path.dirname(file), { recursive: true });
    fs.writeFileSync(file, JSON.stringify(json), 'utf8');
  }
  return readVersion(root, id);
}

export const fabricId = (loaderVersion: string, mc: string) => `fabric-loader-${loaderVersion}-${mc}`;

export async function resolveFabricLoader(mc: string): Promise<string> {
  const list = await fetchJson<any[]>(`${FABRIC_META}/versions/loader/${mc}`);
  const first = list.find((x) => x.loader?.stable) ?? list[0];
  if (!first) throw new Error(`Fabric nie obsługuje Minecrafta ${mc}.`);
  return first.loader.version as string;
}

async function ensureFabricJson(root: string, mc: string, loaderVersion: string, id: string): Promise<void> {
  const file = path.join(versionDir(root, id), `${id}.json`);
  if (fs.existsSync(file)) return;
  const profile = await fetchJson(`${FABRIC_META}/versions/loader/${mc}/${loaderVersion}/profile/json`);
  profile.id = id;
  profile.inheritsFrom = mc;
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, JSON.stringify(profile), 'utf8');
}

export function hasFabricInstall(root: string, mc: string): boolean {
  const dir = path.join(root, 'versions');
  if (!fs.existsSync(dir)) return false;
  return fs
    .readdirSync(dir)
    .some((d) => d.startsWith('fabric-loader-') && d.endsWith(`-${mc}`) && fs.existsSync(path.join(dir, d, `${d}.json`)));
}

/** Łączy wersję z jej `inheritsFrom` (np. profil Fabric + wersja bazowa). */
export function resolveVersion(root: string, id: string): VersionJson {
  const json = readVersion(root, id);
  if (!json.inheritsFrom) return json;
  const parent = resolveVersion(root, json.inheritsFrom);
  return {
    ...parent,
    ...json,
    inheritsFrom: undefined,
    libraries: [...(json.libraries ?? []), ...parent.libraries],
    arguments: {
      game: [...(parent.arguments?.game ?? []), ...(json.arguments?.game ?? [])],
      jvm: [...(parent.arguments?.jvm ?? []), ...(json.arguments?.jvm ?? [])],
    },
  };
}

// ---------------------------------------------------------------- biblioteki

export function mavenPath(name: string): string {
  const [group, artifact, version, classifier] = name.split(':');
  const file = `${artifact}-${version}${classifier ? `-${classifier}` : ''}.jar`;
  return `${group.replace(/\./g, '/')}/${artifact}/${version}/${file}`;
}

/** Ustala, co pobrać, co dodać do classpath i co rozpakować jako natywy (tylko Windows). */
export function planLibraries(root: string, v: VersionJson): { files: LibFile[]; classpath: string[]; natives: NativeJar[] } {
  const files: LibFile[] = [];
  const classpath: string[] = [];
  const natives: NativeJar[] = [];
  const seen = new Set<string>();
  const libDir = path.join(root, 'libraries');

  for (const lib of v.libraries) {
    if (!rulesAllow(lib.rules)) continue;
    const parts = lib.name.split(':');
    const classifier = parts[3] ?? '';

    // Stary format natywów: pole `natives` + classifiers.
    if (lib.natives?.windows) {
      const key = lib.natives.windows.replace('${arch}', '64');
      const art = lib.downloads?.classifiers?.[key];
      if (art) {
        const dest = path.join(libDir, art.path);
        files.push({ url: art.url, dest, sha1: art.sha1, size: art.size });
        natives.push({ jar: dest, exclude: lib.extract?.exclude ?? [] });
      }
      continue;
    }
    // Nowy format natywów: osobna biblioteka z klasyfikatorem natives-windows.
    if (classifier.startsWith('natives-')) {
      if (classifier !== 'natives-windows') continue;
      const art = lib.downloads?.artifact;
      if (art) {
        const dest = path.join(libDir, art.path);
        files.push({ url: art.url, dest, sha1: art.sha1, size: art.size });
        natives.push({ jar: dest, exclude: lib.extract?.exclude ?? [] });
      }
      continue;
    }

    const key = `${parts[0]}:${parts[1]}:${classifier}`;
    if (seen.has(key)) continue; // pierwsza wygrywa (biblioteki Fabric idą przed bazowymi)
    seen.add(key);

    const art = lib.downloads?.artifact;
    if (art) {
      const dest = path.join(libDir, art.path);
      files.push({ url: art.url, dest, sha1: art.sha1, size: art.size });
      classpath.push(dest);
    } else if (lib.url) {
      const rel = mavenPath(lib.name);
      const dest = path.join(libDir, rel);
      files.push({ url: `${lib.url.replace(/\/?$/, '/')}${rel}`, dest, sha1: lib.sha1, size: lib.size });
      classpath.push(dest);
    }
  }
  return { files, classpath, natives };
}

/** Rozpakowuje natywy do katalogu; pomija, jeśli znacznik pasuje (DLL-e mogą być zablokowane przez grę). */
export function extractNatives(list: NativeJar[], dir: string): void {
  const marker = path.join(dir, '.globaldlc-ok');
  const signature = list.map((n) => path.basename(n.jar)).join('|');
  if (fs.existsSync(marker) && fs.readFileSync(marker, 'utf8') === signature) return;

  fs.rmSync(dir, { recursive: true, force: true });
  fs.mkdirSync(dir, { recursive: true });
  for (const n of list) {
    const zip = new AdmZip(n.jar);
    for (const entry of zip.getEntries()) {
      if (entry.isDirectory) continue;
      if (entry.entryName.startsWith('META-INF') || n.exclude.some((x) => entry.entryName.startsWith(x))) continue;
      fs.writeFileSync(path.join(dir, path.basename(entry.entryName)), entry.getData());
    }
  }
  fs.writeFileSync(marker, signature, 'utf8');
}

// ---------------------------------------------------------------- instalacja

/**
 * Przygotowuje wszystko, co potrzebne do startu: JSON wersji (+Fabric), klient,
 * biblioteki, natywy i zasoby. Pliki już poprawne są pomijane.
 */
export async function installVersion(
  root: string,
  mc: string,
  loader: Loader,
  report: Report,
): Promise<PreparedVersion> {
  // Już raz zainstalowane i wszystkie pliki są na dysku: bez sieci i bez liczenia sum - od razu do gry.
  const cacheFile = path.join(versionDir(root, mc), `.prepared-${loader}.json`);
  const cached = readPrepared(cacheFile);
  if (cached) {
    report('Wszystko gotowe', 1);
    return cached;
  }

  report('Sprawdzam wersję Minecrafta', null);
  const base = await loadBaseVersion(root, mc);
  let version: VersionJson = base;

  if (loader === 'fabric') {
    report('Pobieram loader Fabric', null);
    const lv = await resolveFabricLoader(mc);
    const id = fabricId(lv, mc);
    await ensureFabricJson(root, mc, lv, id);
    version = resolveVersion(root, id);
  }

  const client = base.downloads?.client;
  if (!client) throw new Error(`Wersja ${mc} nie zawiera klienta.`);
  const clientJar = path.join(versionDir(root, mc), `${mc}.jar`);
  report(`Pobieram klienta ${mc}`, null);
  await downloadFile(client.url, clientJar, { sha1: client.sha1 });

  const plan = planLibraries(root, version);
  const total = plan.files.length;
  let done = 0;
  report(`Biblioteki 0/${total}`, 0);
  await pool(plan.files, 8, async (f) => {
    await downloadFile(f.url, f.dest, { sha1: f.sha1, size: f.size });
    done++;
    report(`Biblioteki ${done}/${total}`, total ? done / total : 1);
  });

  const nativesDir = path.join(root, 'natives', mc);
  extractNatives(plan.natives, nativesDir);

  if (base.assetIndex) {
    const idx = base.assetIndex;
    const indexFile = path.join(root, 'assets', 'indexes', `${idx.id}.json`);
    await downloadFile(idx.url, indexFile, { sha1: idx.sha1 });
    const objects = Object.values(
      (JSON.parse(fs.readFileSync(indexFile, 'utf8')).objects ?? {}) as Record<string, { hash: string; size: number }>,
    );
    let a = 0;
    report(`Zasoby 0/${objects.length}`, 0);
    await pool(objects, 16, async (o) => {
      const sub = o.hash.slice(0, 2);
      await downloadFile(`${ASSET_URL}${sub}/${o.hash}`, path.join(root, 'assets', 'objects', sub, o.hash), {
        size: o.size,
      });
      a++;
      if (a % 25 === 0 || a === objects.length) report(`Zasoby ${a}/${objects.length}`, objects.length ? a / objects.length : 1);
    });
  }

  const prepared: PreparedVersion = {
    version,
    clientJar,
    classpath: [...plan.classpath, clientJar],
    nativesDir,
    javaMajor: base.javaVersion?.majorVersion ?? 8,
  };
  const assetIndex = base.assetIndex ? path.join(root, 'assets', 'indexes', `${base.assetIndex.id}.json`) : null;
  try {
    fs.writeFileSync(cacheFile, JSON.stringify({ prepared, assetIndex }));
  } catch {
    // bez zapisu następny start po prostu sprawdzi wszystko jeszcze raz
  }
  return prepared;
}

/**
 * Zapamiętana gotowa instalacja, jeśli nadal kompletna: istnieją wszystkie jary z classpath, natywne biblioteki
 * i zasoby z indeksu (samo istnienie plików - szybkie, bez sum SHA-1). Inaczej null i pełne sprawdzenie.
 */
function readPrepared(file: string): PreparedVersion | null {
  try {
    if (!fs.existsSync(file)) return null;
    const { prepared, assetIndex } = JSON.parse(fs.readFileSync(file, 'utf8')) as { prepared: PreparedVersion; assetIndex: string | null };
    if (!prepared?.classpath?.length || !prepared.classpath.every((f) => fs.existsSync(f))) return null;
    if (!fs.existsSync(prepared.nativesDir)) return null;
    if (assetIndex) {
      if (!fs.existsSync(assetIndex)) return null;
      const root = path.resolve(assetIndex, '..', '..');
      const objects = Object.values(
        (JSON.parse(fs.readFileSync(assetIndex, 'utf8')).objects ?? {}) as Record<string, { hash: string }>,
      );
      // jedna lista plików na podkatalog zamiast tysięcy osobnych sprawdzeń
      const listed = new Map<string, Set<string>>();
      const has = (hash: string) => {
        const sub = hash.slice(0, 2);
        let set = listed.get(sub);
        if (!set) {
          const dir = path.join(root, 'objects', sub);
          set = new Set(fs.existsSync(dir) ? fs.readdirSync(dir) : []);
          listed.set(sub, set);
        }
        return set.has(hash);
      };
      if (!objects.every((o) => has(o.hash))) return null;
    }
    return prepared;
  } catch {
    return null;
  }
}
