import { contextBridge, ipcRenderer } from 'electron';
import type { LauncherApi } from '../shared/types';

const invoke = <T = unknown>(channel: string, ...args: unknown[]): Promise<T> =>
  ipcRenderer.invoke(channel, ...args) as Promise<T>;

function subscribe<T>(channel: string, cb: (payload: T) => void): () => void {
  const listener = (_event: unknown, payload: T) => cb(payload);
  ipcRenderer.on(channel, listener);
  return () => {
    ipcRenderer.removeListener(channel, listener);
  };
}

const api: LauncherApi = {
  getState: () => invoke('state:get'),
  updateSettings: (patch) => invoke('settings:update', patch),
  saveProfile: (profile) => invoke('profile:save', profile),
  createProfile: (fromId) => invoke('profile:create', fromId),
  deleteProfile: (id) => invoke('profile:delete', id),
  selectProfile: (id) => invoke('profile:select', id),
  profileStatus: (id) => invoke('profile:status', id),
  listVersions: () => invoke('versions:list'),
  detectJava: () => invoke('java:detect'),
  chooseFolder: () => invoke('dialog:folder'),
  chooseJava: () => invoke('dialog:java'),
  openPath: (p) => invoke('shell:open', p),
  openExternal: (url) => invoke('shell:external', url),
  login: () => invoke('auth:login'),
  cancelLogin: () => invoke('auth:cancel'),
  logout: () => invoke('auth:logout'),
  play: (id) => invoke('game:play', id),
  listMods: (id) => invoke('mods:list', id),
  setModEnabled: (profileId, file, enabled) => invoke('mods:toggle', { profileId, file, enabled }),
  addMods: (profileId) => invoke('mods:add', profileId),
  removeMod: (profileId, file) => invoke('mods:remove', { profileId, file }),
  openModsFolder: (profileId) => invoke('mods:folder', profileId),
  getLogs: () => invoke('logs:get'),
  logFile: () => invoke('logs:file'),
  checkUpdate: () => invoke('update:check'),
  checkClientUpdate: () => invoke('client:check'),
  downloadClientUpdate: () => invoke('client:download'),
  onClientProgress: (cb) => subscribe('client:progress', cb),
  windowControl: (action) => invoke('win:control', action),
  onProgress: (cb) => subscribe('progress', cb),
  onAuthCode: (cb) => subscribe('auth:code', cb),
  onLog: (cb) => subscribe('log:line', cb),
  onGame: (cb) => subscribe('game:event', cb),
  runningGames: () => invoke('game:running'),
  stopGame: (id) => invoke('game:stop', id),
  onMaximized: (cb) => subscribe('win:maximized', cb),
};

contextBridge.exposeInMainWorld('launcher', api);
