import { app, BrowserWindow, dialog, ipcMain, shell, type OpenDialogOptions } from 'electron';
import path from 'node:path';
import { loginMicrosoft, loginReady, logout } from './auth';
import { detectJava } from './java';
import { listMods, addMods, modsFolder, removeMod, setModEnabled } from './mods';
import { instanceDir, playProfile, profileStatus } from './game';
import { checkClientUpdate, downloadClientUpdate } from './clientUpdate';
import { log, logFilePath, onLog, recentLogs } from './logger';
import { listVersions } from './minecraft';
import * as store from './store';
import { requestJson } from './net';
import { AppState, Profile, Settings, UpdateInfo } from '../shared/types';

const APP_VERSION = '1.0.0';

let win: BrowserWindow | null = null;
let loginAbort: AbortController | null = null;
const running = new Set<string>();
/** Procesy uruchomionych gier (po profilu) - do przycisku „Wyłącz grę”. */
const games = new Map<string, import('node:child_process').ChildProcess>();
let clientDownloading = false;

function openDialog(options: OpenDialogOptions) {
  return win ? dialog.showOpenDialog(win, options) : dialog.showOpenDialog(options);
}

function send(channel: string, payload?: unknown): void {
  if (win && !win.isDestroyed()) win.webContents.send(channel, payload);
}

function appState(): AppState {
  const ready = loginReady();
  // bez logowania Microsoft jedyną drogą do gry jest tryb offline - włączamy go sam, zamiast pokazywać błąd
  if (!ready && !store.getAccount() && !store.getSettings().offlineMode) store.updateSettings({ offlineMode: true });
  return {
    loginReady: ready,
    version: APP_VERSION,
    settings: store.getSettings(),
    profiles: store.getProfiles(),
    account: store.getAccount(),
    defaultGameRoot: store.defaultGameRoot(),
  };
}

function profileOf(id: string): Profile {
  return store.getProfile(id);
}

function compareVersions(a: string, b: string): number {
  const pa = a.replace(/^v/, '').split('.').map((n) => parseInt(n, 10) || 0);
  const pb = b.replace(/^v/, '').split('.').map((n) => parseInt(n, 10) || 0);
  for (let i = 0; i < Math.max(pa.length, pb.length); i++) {
    const d = (pa[i] ?? 0) - (pb[i] ?? 0);
    if (d !== 0) return d;
  }
  return 0;
}

async function checkUpdate(): Promise<UpdateInfo> {
  const url = store.getSettings().updateUrl.trim();
  if (!url) {
    return { status: 'unknown', message: 'Nie skonfigurowano adresu aktualizacji (Ustawienia → Aktualizacje).' };
  }
  try {
    const r = await requestJson(url);
    if (!r.ok || !r.json.version) throw new Error(`HTTP ${r.status}`);
    const latest = String(r.json.version);
    if (compareVersions(latest, APP_VERSION) > 0) {
      return { status: 'available', latest, url: r.json.url, message: `Dostępna wersja ${latest}` };
    }
    return { status: 'current', latest, message: 'Masz aktualną wersję' };
  } catch (e) {
    return { status: 'error', message: `Nie udało się sprawdzić aktualizacji: ${String(e)}` };
  }
}

function createWindow(): void {
  win = new BrowserWindow({
    width: 1180,
    height: 800,
    minWidth: 980,
    minHeight: 680,
    frame: false,
    show: false,
    backgroundColor: '#070a16',
    title: 'GlobalDLCLauncher',
    icon: path.join(__dirname, '..', '..', 'build', 'icon.png'),
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
    },
  });
  win.once('ready-to-show', () => win?.show());
  win.on('maximize', () => send('win:maximized', true));
  win.on('unmaximize', () => send('win:maximized', false));
  win.on('closed', () => {
    win = null;
  });
  // dist-electron/main/main.js → ../../dist/index.html
  void win.loadFile(path.join(__dirname, '..', '..', 'dist', 'index.html'));
}

function registerIpc(): void {
  ipcMain.handle('state:get', () => appState());

  ipcMain.handle('settings:update', (_e, patch: Partial<Settings>) => {
    store.updateSettings(patch ?? {});
    return appState();
  });

  ipcMain.handle('profile:save', (_e, profile: Profile) => {
    store.upsertProfile(profile);
    return appState();
  });
  ipcMain.handle('profile:create', (_e, fromId: string | null) => {
    store.createProfile(fromId);
    return appState();
  });
  ipcMain.handle('profile:delete', (_e, id: string) => {
    if (running.has(id)) throw new Error('Nie można usunąć profilu, którego gra jest uruchomiona.');
    store.deleteProfile(id);
    return appState();
  });
  ipcMain.handle('profile:select', (_e, id: string) => {
    store.setSelectedProfile(id);
    return appState();
  });
  ipcMain.handle('profile:status', (_e, id: string) => profileStatus(profileOf(id)));

  ipcMain.handle('versions:list', () => listVersions());
  ipcMain.handle('java:detect', () => {
    const s = store.getSettings();
    return detectJava(s.javaPath ? [s.javaPath] : []);
  });

  ipcMain.handle('dialog:folder', async () => {
    const r = await openDialog({ properties: ['openDirectory', 'createDirectory'] });
    return r.canceled ? null : r.filePaths[0];
  });
  ipcMain.handle('dialog:java', async () => {
    const r = await openDialog({
      properties: ['openFile'],
      filters: [{ name: 'Java', extensions: ['exe'] }],
    });
    return r.canceled ? null : r.filePaths[0];
  });

  ipcMain.handle('shell:open', async (_e, p: string) => {
    const err = await shell.openPath(p);
    if (err) throw new Error(err);
  });
  ipcMain.handle('shell:external', (_e, url: string) => {
    if (!/^https:\/\//.test(url)) throw new Error('Dozwolone są tylko adresy https.');
    return shell.openExternal(url);
  });

  ipcMain.handle('auth:login', async () => {
    if (loginAbort) throw new Error('Logowanie już trwa.');
    loginAbort = new AbortController();
    log('INFO', 'Rozpoczynam logowanie Microsoft');
    try {
      const w = BrowserWindow.getFocusedWindow() ?? BrowserWindow.getAllWindows()[0] ?? null;
      await loginMicrosoft(w, (uri) => {
        send('auth:code', { userCode: '', uri });
        void shell.openExternal(uri);
      }, loginAbort.signal);
      // zalogowany: gra idzie na koncie, nie w trybie offline
      if (store.getSettings().offlineMode) store.updateSettings({ offlineMode: false });
      if (w) {
        if (w.isMinimized()) w.restore();
        w.focus();
      }
      return appState();
    } catch (e) {
      log('ERROR', `Logowanie nieudane: ${String(e instanceof Error ? e.message : e)}`);
      throw e;
    } finally {
      loginAbort = null;
      send('auth:code', null);
    }
  });
  ipcMain.handle('auth:cancel', () => {
    loginAbort?.abort();
  });
  ipcMain.handle('auth:logout', () => {
    logout();
    return appState();
  });

  ipcMain.handle('game:play', async (_e, id: string) => {
    if (running.has(id)) throw new Error('Ten profil już działa.');
    const profile = profileOf(id);
    running.add(id);
    try {
      await playProfile(profile, {
        progress: (p) => send('progress', p),
        gameLine: (line) => send('log:line', `[gra] ${line}`),
        started: (child) => {
          games.set(id, child);
          send('game:event', { type: 'started', profileId: id });
          if (store.getSettings().minimizeOnLaunch) win?.minimize();
        },
        exited: (code) => {
          running.delete(id);
          games.delete(id);
          send('game:event', { type: 'exit', profileId: id, code });
          win?.restore();
        },
      });
    } catch (e) {
      running.delete(id);
      throw e;
    }
  });

  ipcMain.handle('game:running', () => [...running]);
  ipcMain.handle('game:stop', (_e, id: string) => {
    const child = games.get(id);
    if (!child || child.exitCode !== null) return false;
    log('INFO', 'Zamykam grę na prośbę gracza');
    child.kill();
    return true;
  });

  ipcMain.handle('mods:list', (_e, id: string) => listMods(instanceDir(store.getSettings(), profileOf(id))));
  ipcMain.handle('mods:toggle', (_e, a: { profileId: string; file: string; enabled: boolean }) => {
    const dir = instanceDir(store.getSettings(), profileOf(a.profileId));
    setModEnabled(dir, a.file, a.enabled);
    return listMods(dir);
  });
  ipcMain.handle('mods:add', async (_e, id: string) => {
    const dir = instanceDir(store.getSettings(), profileOf(id));
    const r = await openDialog({
      properties: ['openFile', 'multiSelections'],
      filters: [{ name: 'Mody Fabric', extensions: ['jar'] }],
    });
    if (r.canceled) return listMods(dir);
    const n = addMods(dir, r.filePaths);
    log('INFO', `Dodano modów: ${n}`);
    return listMods(dir);
  });
  ipcMain.handle('mods:remove', (_e, a: { profileId: string; file: string }) => {
    const dir = instanceDir(store.getSettings(), profileOf(a.profileId));
    removeMod(dir, a.file);
    return listMods(dir);
  });
  ipcMain.handle('mods:folder', (_e, id: string) => {
    const dir = modsFolder(instanceDir(store.getSettings(), profileOf(id)));
    return shell.openPath(dir).then((err) => {
      if (err) throw new Error(err);
    });
  });

  ipcMain.handle('logs:get', () => recentLogs());
  ipcMain.handle('logs:file', () => logFilePath());
  ipcMain.handle('update:check', () => checkUpdate());

  ipcMain.handle('client:check', () => {
    const s = store.getSettings();
    const profile = store.getProfiles().find((p) => p.id === s.selectedProfileId);
    const target = profile?.loader === 'fabric' ? { instanceDir: instanceDir(s, profile), profile } : null;
    return checkClientUpdate(s.clientUpdateUrl, target);
  });
  ipcMain.handle('client:download', async () => {
    if (clientDownloading) throw new Error('Pobieranie klienta już trwa.');
    clientDownloading = true;
    try {
      const s = store.getSettings();
      const profile = store.getProfiles().find((p) => p.id === s.selectedProfileId);
      const target = profile?.loader === 'fabric' ? { instanceDir: instanceDir(s, profile), profile } : null;
      return await downloadClientUpdate(s.clientUpdateUrl, target, running.size > 0, (f) => send('client:progress', f));
    } catch (e) {
      log('ERROR', `Aktualizacja klienta nieudana: ${String(e instanceof Error ? e.message : e)}`);
      throw e;
    } finally {
      clientDownloading = false;
    }
  });

  ipcMain.handle('win:control', (_e, action: 'minimize' | 'maximize' | 'close') => {
    if (!win) return;
    if (action === 'minimize') win.minimize();
    else if (action === 'maximize') (win.isMaximized() ? win.unmaximize() : win.maximize());
    else win.close();
  });
}

const gotLock = app.requestSingleInstanceLock();
if (!gotLock) {
  app.quit();
} else {
  app.on('second-instance', () => {
    if (!win) return;
    if (win.isMinimized()) win.restore();
    win.focus();
  });
  app.on('window-all-closed', () => app.quit());
  void app.whenReady().then(() => {
    registerIpc();
    onLog((line) => send('log:line', line));
    createWindow();
    log('INFO', `Launcher ${APP_VERSION} uruchomiony`);
  });
}
