import { app, safeStorage } from 'electron';
import fs from 'node:fs';
import path from 'node:path';
import {
  AccountInfo,
  DEFAULT_PROFILE_FIELDS,
  DEFAULT_SETTINGS,
  Profile,
  Settings,
} from '../shared/types';

/** Sekrety sesji (tokeny) — zapisywane wyłącznie zaszyfrowane przez DPAPI (safeStorage). */
export interface Secrets {
  mcAccessToken?: string;
  mcExpiresAt?: number;
  msRefreshToken?: string;
}

interface Stored {
  settings?: Partial<Settings>;
  profiles?: Profile[];
  account?: AccountInfo | null;
  secrets?: string;
}

interface Data {
  settings: Settings;
  profiles: Profile[];
  account: AccountInfo | null;
  secrets: Secrets;
}

let data: Data | null = null;

const configFile = () => path.join(app.getPath('userData'), 'launcher-config.json');

export function defaultGameRoot(): string {
  return path.join(app.getPath('appData'), '.globaldlc');
}

function seal(text: string): string {
  if (!safeStorage.isEncryptionAvailable()) {
    throw new Error('Systemowe szyfrowanie (DPAPI) jest niedostępne — nie można bezpiecznie zapisać logowania.');
  }
  return safeStorage.encryptString(text).toString('base64');
}

function unseal(blob: string): Secrets {
  if (!blob || !safeStorage.isEncryptionAvailable()) return {};
  try {
    return JSON.parse(safeStorage.decryptString(Buffer.from(blob, 'base64'))) as Secrets;
  } catch {
    return {};
  }
}

function load(): Data {
  if (data) return data;
  let raw: Stored = {};
  try {
    if (fs.existsSync(configFile())) raw = JSON.parse(fs.readFileSync(configFile(), 'utf8')) as Stored;
  } catch {
    raw = {};
  }
  const settings: Settings = { ...DEFAULT_SETTINGS, ...(raw.settings ?? {}) };
  if (!settings.gameRoot) settings.gameRoot = defaultGameRoot();
  // Stare lub usunięte motywy wracają do domyślnego, żeby nie zostawić pustego tła.
  if (!['night', 'natural', 'sunset', 'ember'].includes(settings.background)) settings.background = 'night';
  const profiles: Profile[] = raw.profiles?.length
    ? raw.profiles
    : [{ id: 'profil-1', name: 'Fabric 1.21.4', ...DEFAULT_PROFILE_FIELDS }];
  if (!profiles.some((p) => p.id === settings.selectedProfileId)) {
    settings.selectedProfileId = profiles[0].id;
  }
  data = {
    settings,
    profiles,
    account: raw.account ?? null,
    secrets: unseal(raw.secrets ?? ''),
  };
  return data;
}

function save(): void {
  const d = load();
  const out: Stored = {
    settings: d.settings,
    profiles: d.profiles,
    account: d.account,
    secrets: Object.keys(d.secrets).length ? seal(JSON.stringify(d.secrets)) : '',
  };
  const file = configFile();
  fs.mkdirSync(path.dirname(file), { recursive: true });
  const tmp = `${file}.tmp`;
  fs.writeFileSync(tmp, JSON.stringify(out, null, 2), 'utf8');
  fs.renameSync(tmp, file);
}

export function getSettings(): Settings {
  return { ...load().settings };
}

export function updateSettings(patch: Partial<Settings>): Settings {
  const d = load();
  for (const key of Object.keys(DEFAULT_SETTINGS) as (keyof Settings)[]) {
    if (key in patch) (d.settings as unknown as Record<string, unknown>)[key] = patch[key];
  }
  save();
  return { ...d.settings };
}

export function getProfiles(): Profile[] {
  return load().profiles.map((p) => ({ ...p }));
}

export function getProfile(id: string): Profile {
  const p = load().profiles.find((x) => x.id === id);
  if (!p) throw new Error('Nie ma takiego profilu.');
  return { ...p };
}

export function upsertProfile(profile: Profile): void {
  const d = load();
  const clean: Profile = {
    ...profile,
    name: profile.name.trim() || 'Profil',
    ram: Math.min(Math.max(Math.round(profile.ram), 1024), 65536),
  };
  const idx = d.profiles.findIndex((p) => p.id === clean.id);
  if (idx >= 0) d.profiles[idx] = clean;
  else d.profiles.push(clean);
  save();
}

export function createProfile(fromId: string | null): Profile {
  const d = load();
  const src = d.profiles.find((p) => p.id === fromId) ?? null;
  const profile: Profile = {
    ...(src ?? { id: '', name: '', ...DEFAULT_PROFILE_FIELDS }),
    id: `p-${Date.now().toString(36)}`,
    name: src ? `${src.name} (kopia)` : `Profil ${d.profiles.length + 1}`,
  };
  d.profiles.push(profile);
  save();
  return { ...profile };
}

export function deleteProfile(id: string): void {
  const d = load();
  if (d.profiles.length <= 1) throw new Error('Musi zostać przynajmniej jeden profil.');
  d.profiles = d.profiles.filter((p) => p.id !== id);
  if (d.settings.selectedProfileId === id) d.settings.selectedProfileId = d.profiles[0].id;
  save();
}

export function setSelectedProfile(id: string): void {
  const d = load();
  if (!d.profiles.some((p) => p.id === id)) throw new Error('Nie ma takiego profilu.');
  d.settings.selectedProfileId = id;
  save();
}

export function getAccount(): AccountInfo | null {
  return load().account ? { ...load().account! } : null;
}

export function getSecrets(): Secrets {
  return { ...load().secrets };
}

export function setSession(account: AccountInfo, secrets: Secrets): void {
  const d = load();
  d.account = account;
  d.secrets = secrets;
  save();
}

export function clearSession(): void {
  const d = load();
  d.account = null;
  d.secrets = {};
  save();
}
