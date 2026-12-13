// Orkiestracja: status profilu, instalacja + start gry dla wybranego profilu.

import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import type { JavaInfo, Profile, ProfileStatus, ProgressEvent, Settings } from '../shared/types';
import { getValidSession } from './auth';
import { ensureFabricApi, installCheatMod, mcSupported } from './cheat';
import { detectJava, pickJava, probeJava } from './java';
import { launchGame } from './launch';
import { log } from './logger';
import { hasFabricInstall, installVersion, loadBaseVersion } from './minecraft';
import { getAccount, getSettings } from './store';

export const instanceDir = (s: Settings, p: Profile) => path.join(s.gameRoot, 'instances', p.id);

/** Znajduje Javę o wymaganej wersji: najpierw jawna ścieżka, potem autodetekcja. */
export async function resolveJava(profile: Profile, settings: Settings, required: number): Promise<JavaInfo> {
  const custom = profile.javaPath || settings.javaPath;
  if (custom) {
    const j = await probeJava(custom);
    if (!j) throw new Error(`Nie można uruchomić Javy z podanej ścieżki: ${custom}`);
    if (j.major < required) throw new Error(`Wybrana Java ${j.major} jest za stara — ta wersja Minecrafta wymaga Javy ${required}+.`);
    return j;
  }
  const best = pickJava(await detectJava(), required);
  if (!best) {
    throw new Error(
      `Nie znaleziono Javy ${required}+. Zainstaluj Eclipse Temurin ${required} (adoptium.net) lub wskaż java.exe w Ustawieniach.`,
    );
  }
  return best;
}

export async function profileStatus(profile: Profile): Promise<ProfileStatus> {
  const s = getSettings();
  const dir = instanceDir(s, profile);
  let requiredJava = 21;
  try {
    const base = await loadBaseVersion(s.gameRoot, profile.mcVersion);
    requiredJava = base.javaVersion?.majorVersion ?? 8;
  } catch (e) {
    log('WARN', `Nie udało się sprawdzić wymagań wersji ${profile.mcVersion}: ${String(e)}`);
  }

  let java: JavaInfo | null = null;
  try {
    java = await resolveJava(profile, s, requiredJava);
  } catch {
    java = null;
  }

  const jar = path.join(s.gameRoot, 'versions', profile.mcVersion, `${profile.mcVersion}.jar`);
  const loaderOk = profile.loader === 'vanilla' || hasFabricInstall(s.gameRoot, profile.mcVersion);
  const checks = [
    { label: 'Konto Microsoft', ok: !!getAccount() },
    { label: `Java ${requiredJava}+`, ok: !!java },
    { label: `Pliki Minecraft ${profile.mcVersion}`, ok: fs.existsSync(jar) },
    { label: profile.loader === 'fabric' ? 'Loader Fabric' : 'Wersja vanilla', ok: loaderOk },
  ];
  return {
    instanceDir: dir,
    requiredJava,
    java,
    checks,
    ready: checks.every((c) => c.ok),
  };
}

export interface PlayHooks {
  progress: (p: ProgressEvent) => void;
  gameLine: (line: string) => void;
  started: (child: import('node:child_process').ChildProcess) => void;
  exited: (code: number | null) => void;
}

/** Tryb testowy bez konta: lokalny nick i UUID wyliczone jak w serwerach offline (UUIDv3 z „OfflinePlayer:nick”). */
function offlineSession(name = 'GraczTest') {
  const h = crypto.createHash('md5').update(`OfflinePlayer:${name}`).digest();
  h[6] = (h[6] & 0x0f) | 0x30;
  h[8] = (h[8] & 0x3f) | 0x80;
  const hex = h.toString('hex');
  const uuid = `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
  return { name, uuid, token: '0' };
}

/** Instaluje brakujące pliki, wybiera Javę i uruchamia grę. Zwraca po starcie procesu. */
export async function playProfile(profile: Profile, hooks: PlayHooks): Promise<void> {
  const s = getSettings();
  const dir = instanceDir(s, profile);
  const prog = (stage: string, fraction: number | null) => hooks.progress({ active: true, stage, fraction });
  try {
    log('INFO', `Start profilu „${profile.name}” (Minecraft ${profile.mcVersion}, ${profile.loader})`);
    prog('Sprawdzam konto', null);
    const session = s.offlineMode && !getAccount() ? offlineSession() : await getValidSession();
    if (s.offlineMode && !getAccount()) log('WARN', 'Tryb testowy offline — gra bez konta Microsoft');

    prog('Sprawdzam klienta GlobalDLC', null);
    const cheat = installCheatMod(dir, profile);
    if (cheat) {
      prog('Sprawdzam Fabric API', null);
      await ensureFabricApi(dir);
    }
    // Klient to mod Fabric — bez loadera gra go nie załaduje.
    const loader = cheat || profile.loader === 'fabric' ? 'fabric' : profile.loader;
    if (cheat && profile.loader !== 'fabric') {
      log('INFO', `Profil „${profile.name}” uruchamiam z Fabric, żeby klient się załadował`);
    } else if (!cheat && profile.loader === 'vanilla' && mcSupported(profile.mcVersion)) {
      log('WARN', 'Brak jara klienta — gra wystartuje bez cheata');
    }

    const prepared = await installVersion(s.gameRoot, profile.mcVersion, loader, prog);

    prog('Sprawdzam Javę', null);
    const java = await resolveJava(profile, s, prepared.javaMajor);
    log('INFO', `Java ${java.version} (${java.path})`);

    prog('Uruchamiam Minecraft', null);
    const child = launchGame({
      javaPath: java.path,
      root: s.gameRoot,
      instanceDir: dir,
      prepared,
      ram: profile.ram,
      jvmArgs: profile.jvmArgs,
      settings: s,
      session,
      launcherVersion: '1.0.0',
      onLine: (line) => hooks.gameLine(line),
      onExit: (code) => {
        log('INFO', `Minecraft zakończył działanie (kod ${code ?? 'brak'})`);
        hooks.exited(code);
      },
    });
    hooks.started(child);
  } catch (e) {
    log('ERROR', `Nie udało się uruchomić gry: ${e instanceof Error ? e.message : String(e)}`);
    throw e;
  } finally {
    hooks.progress({ active: false, stage: '', fraction: null });
  }
}
