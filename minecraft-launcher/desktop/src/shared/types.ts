// Typy i kontrakt IPC współdzielone przez proces główny i renderer.

export type Loader = 'vanilla' | 'fabric';
export type Background = 'nebula' | 'galaxy' | 'blackhole' | 'orion' | 'blobs' | 'mesh';

export interface Profile {
  id: string;
  name: string;
  /** Krótka notatka pokazywana na karcie wersji (np. „paczka FPS”). */
  note: string;
  mcVersion: string;
  loader: Loader;
  /** Pamięć przydzielona grze w MB. */
  ram: number;
  /** Ścieżka do java.exe; pusta = ustawienie globalne / autodetekcja. */
  javaPath: string;
  jvmArgs: string;
}

export interface Settings {
  gameRoot: string;
  resolutionWidth: number;
  resolutionHeight: number;
  fullscreen: boolean;
  minimizeOnLaunch: boolean;
  javaPath: string;
  background: Background;
  msClientId: string;
  updateUrl: string;
  supportUrl: string;
  docsUrl: string;
  selectedProfileId: string;
  /** Tryb testowy: uruchamia grę bez konta Microsoft (tylko do lokalnych testów). */
  offlineMode: boolean;
  /** Kolory akcentu (gradient od–do), hex. */
  accentA: string;
  accentB: string;
  /** Manifest aktualizacji klienta GlobalDLC (JSON: version, url, sha256, size, notes). */
  clientUpdateUrl: string;
}

export interface AccountInfo {
  name: string;
  uuid: string;
}

export interface AppState {
  version: string;
  settings: Settings;
  profiles: Profile[];
  account: AccountInfo | null;
  defaultGameRoot: string;
  /** false, gdy launcher nie ma ID aplikacji Microsoft - wtedy nie ma przycisków logowania, gra idzie offline. */
  loginReady: boolean;
}

export interface CheckItem {
  label: string;
  ok: boolean;
}

export interface ProfileStatus {
  instanceDir: string;
  requiredJava: number;
  java: JavaInfo | null;
  checks: CheckItem[];
  ready: boolean;
}

export interface ProgressEvent {
  active: boolean;
  stage: string;
  /** 0..1, albo null gdy nie wiadomo (pasek animowany). */
  fraction: number | null;
}

export interface ModInfo {
  file: string;
  enabled: boolean;
  id: string;
  name: string;
  version: string;
  description: string;
  authors: string[];
  sizeKb: number;
  /** Ikona moda z jara jako data URL (png), jeśli jest. */
  icon?: string;
}

export interface JavaInfo {
  path: string;
  major: number;
  version: string;
}

export interface VersionLists {
  release: string[];
  snapshot: string[];
  fabric: string[];
  latest: string;
}

export interface UpdateInfo {
  status: 'current' | 'available' | 'unknown' | 'error';
  latest?: string;
  url?: string;
  message: string;
}

export interface ClientUpdateInfo {
  status: 'current' | 'available' | 'unknown' | 'error';
  installed?: string;
  latest?: string;
  size?: number;
  notes?: string;
  message: string;
}

export interface DeviceCode {
  userCode: string;
  uri: string;
}

export interface GameEvent {
  type: 'started' | 'exit';
  profileId: string;
  code?: number | null;
}

export interface LauncherApi {
  getState(): Promise<AppState>;
  updateSettings(patch: Partial<Settings>): Promise<AppState>;
  saveProfile(profile: Profile): Promise<AppState>;
  createProfile(fromId: string | null): Promise<AppState>;
  deleteProfile(id: string): Promise<AppState>;
  selectProfile(id: string): Promise<AppState>;
  profileStatus(id: string): Promise<ProfileStatus>;
  listVersions(): Promise<VersionLists>;
  detectJava(): Promise<JavaInfo[]>;
  chooseFolder(): Promise<string | null>;
  chooseJava(): Promise<string | null>;
  openPath(path: string): Promise<void>;
  openExternal(url: string): Promise<void>;
  login(): Promise<AppState>;
  cancelLogin(): Promise<void>;
  logout(): Promise<AppState>;
  play(profileId: string): Promise<void>;
  listMods(profileId: string): Promise<ModInfo[]>;
  setModEnabled(profileId: string, file: string, enabled: boolean): Promise<ModInfo[]>;
  addMods(profileId: string): Promise<ModInfo[]>;
  removeMod(profileId: string, file: string): Promise<ModInfo[]>;
  openModsFolder(profileId: string): Promise<void>;
  getLogs(): Promise<string[]>;
  logFile(): Promise<string>;
  checkUpdate(): Promise<UpdateInfo>;
  checkClientUpdate(): Promise<ClientUpdateInfo>;
  downloadClientUpdate(): Promise<ClientUpdateInfo>;
  onClientProgress(cb: (fraction: number | null) => void): () => void;
  windowControl(action: 'minimize' | 'maximize' | 'close'): Promise<void>;
  onProgress(cb: (p: ProgressEvent) => void): () => void;
  onAuthCode(cb: (c: DeviceCode | null) => void): () => void;
  onLog(cb: (line: string) => void): () => void;
  onGame(cb: (e: GameEvent) => void): () => void;
  runningGames(): Promise<string[]>;
  stopGame(profileId: string): Promise<boolean>;
  onMaximized(cb: (v: boolean) => void): () => void;
}

export const AUTHOR = { name: 'bkubiak.dev', url: 'https://bkubiak.dev' } as const;

export const DEFAULT_SETTINGS: Settings = {
  gameRoot: '',
  resolutionWidth: 1280,
  resolutionHeight: 720,
  fullscreen: false,
  minimizeOnLaunch: true,
  javaPath: '',
  background: 'nebula',
  msClientId: '',
  updateUrl: '',
  supportUrl: AUTHOR.url,
  docsUrl: AUTHOR.url,
  selectedProfileId: '',
  offlineMode: false,
  accentA: '#22d3ee',
  accentB: '#6366f1',
  clientUpdateUrl: 'https://raw.githubusercontent.com/polopoko801-sys/globalDLC/main/client-update.json',
};

export const DEFAULT_PROFILE_FIELDS = {
  note: 'konfiguracja podstawowa',
  mcVersion: '1.21.11',
  loader: 'fabric' as Loader,
  ram: 4096,
  javaPath: '',
  jvmArgs: '',
};
