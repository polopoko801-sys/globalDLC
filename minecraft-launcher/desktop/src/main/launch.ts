import { spawn, type ChildProcess } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import type { Settings } from '../shared/types';
import { rulesAllow, type PreparedVersion } from './minecraft';

export interface LaunchInput {
  javaPath: string;
  root: string;
  instanceDir: string;
  prepared: PreparedVersion;
  ram: number;
  jvmArgs: string;
  settings: Settings;
  session: { name: string; uuid: string; token: string };
  launcherVersion: string;
  onLine: (line: string) => void;
  onExit: (code: number | null) => void;
}

/** Buduje pełną listę argumentów `java`: JVM → klasa główna → argumenty gry. */
export function buildCommand(i: LaunchInput): string[] {
  const { prepared: p, session: s, settings } = i;
  const v = p.version;
  const features: Record<string, boolean> = { has_custom_resolution: true };
  const cp = p.classpath.join(path.delimiter);

  const vars: Record<string, string> = {
    auth_player_name: s.name,
    version_name: v.id,
    game_directory: i.instanceDir,
    assets_root: path.join(i.root, 'assets'),
    assets_index_name: v.assetIndex?.id ?? v.assets ?? '',
    auth_uuid: s.uuid,
    auth_access_token: s.token,
    clientid: '',
    auth_xuid: '',
    user_type: 'msa',
    version_type: v.type ?? 'release',
    natives_directory: p.nativesDir,
    launcher_name: 'GlobalDLC Launcher',
    launcher_version: i.launcherVersion,
    classpath: cp,
    library_directory: path.join(i.root, 'libraries'),
    classpath_separator: path.delimiter,
    resolution_width: String(settings.resolutionWidth),
    resolution_height: String(settings.resolutionHeight),
  };
  const sub = (text: string) => text.replace(/\$\{(\w+)\}/g, (m, k: string) => vars[k] ?? m);

  const flatten = (items: unknown[] | undefined, out: string[]) => {
    for (const item of items ?? []) {
      if (typeof item === 'string') {
        out.push(sub(item));
      } else if (item && typeof item === 'object') {
        const rec = item as { rules?: Parameters<typeof rulesAllow>[0]; value?: string | string[] };
        if (!rulesAllow(rec.rules, features)) continue;
        const val = rec.value;
        if (Array.isArray(val)) val.forEach((x) => out.push(sub(x)));
        else if (typeof val === 'string') out.push(sub(val));
      }
    }
    return out;
  };

  const jvm: string[] = [];
  const game: string[] = [];
  const legacy = !!v.minecraftArguments && !(v.arguments?.game?.length);
  if (legacy) {
    game.push(...(v.minecraftArguments ?? '').split(' ').filter(Boolean).map(sub));
    jvm.push(`-Djava.library.path=${p.nativesDir}`, '-cp', cp);
  } else {
    flatten(v.arguments?.jvm, jvm);
    flatten(v.arguments?.game, game);
    if (!jvm.some((a) => a.startsWith('-Djava.library.path'))) jvm.push(`-Djava.library.path=${p.nativesDir}`);
    if (!jvm.includes('-cp')) jvm.push('-cp', cp);
  }

  const userJvm = i.jvmArgs.trim() ? i.jvmArgs.trim().split(/\s+/) : [];
  const memory = [`-Xmx${i.ram}M`, `-Xms${Math.min(i.ram, 512)}M`];
  const fullscreen = settings.fullscreen ? ['--fullscreen'] : [];

  return [...memory, ...userJvm, ...jvm, v.mainClass, ...game, ...fullscreen];
}

/** Uruchamia Javę z grą; wyjście procesu trafia do `onLine`, a koniec do `onExit`. */
export function launchGame(i: LaunchInput): ChildProcess {
  fs.mkdirSync(i.instanceDir, { recursive: true });
  const args = buildCommand(i);
  i.onLine(`Uruchamiam: ${i.javaPath} (${args.length} argumentów), katalog gry: ${i.instanceDir}`);

  // Gra ma przeżyć zamknięcie launchera. Zwykły proces potomny na Windows trafia do job objectu libuv,
  // który system zabija razem z launcherem - detached go z niego wyjmuje. Wyjście idzie do pliku (nie do
  // potoku, który urwałby się po zamknięciu launchera), a launcher czyta ten plik na bieżąco.
  const logDir = path.join(i.instanceDir, 'logs');
  fs.mkdirSync(logDir, { recursive: true });
  const outFile = path.join(logDir, 'launcher-output.log');
  const outFd = fs.openSync(outFile, 'w');
  let child: ChildProcess;
  try {
    child = spawn(i.javaPath, args, {
      cwd: i.instanceDir,
      windowsHide: true,
      detached: true,
      stdio: ['ignore', outFd, outFd],
    });
  } finally {
    fs.closeSync(outFd);
  }
  child.unref();

  let pos = 0;
  let rest = '';
  const readNew = () => {
    let fd: number;
    try {
      fd = fs.openSync(outFile, 'r');
    } catch {
      return;
    }
    try {
      const size = fs.fstatSync(fd).size;
      if (size <= pos) return;
      const buf = Buffer.alloc(size - pos);
      fs.readSync(fd, buf, 0, buf.length, pos);
      pos = size;
      const lines = (rest + buf.toString('utf8')).split(/\r?\n/);
      rest = lines.pop() ?? '';
      for (const line of lines) if (line) i.onLine(line);
    } finally {
      fs.closeSync(fd);
    }
  };
  const timer = setInterval(readNew, 250);
  const stopTail = () => {
    clearInterval(timer);
    readNew();
    if (rest) i.onLine(rest);
    rest = '';
  };

  child.on('error', (e) => {
    stopTail();
    i.onLine(`Nie udało się uruchomić Javy: ${e.message}`);
    i.onExit(-1);
  });
  child.on('exit', (code) => {
    stopTail();
    i.onExit(code);
  });
  return child;
}
