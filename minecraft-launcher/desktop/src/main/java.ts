import { spawn, type ChildProcess } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import type { JavaInfo } from '../shared/types';

/** Uruchamia `java -version` i odczytuje główną wersję (1.8.0_392 → 8, 21.0.2 → 21). */
export function probeJava(exe: string): Promise<JavaInfo | null> {
  return new Promise((resolve) => {
    let out = '';
    let settled = false;
    const finish = (v: JavaInfo | null) => {
      if (!settled) {
        settled = true;
        resolve(v);
      }
    };
    let child: ChildProcess;
    try {
      child = spawn(exe, ['-version'], { windowsHide: true });
    } catch {
      finish(null);
      return;
    }
    const timer = setTimeout(() => {
      child.kill();
      finish(null);
    }, 10_000);
    child.stdout?.on('data', (d: Buffer) => (out += d.toString()));
    child.stderr?.on('data', (d: Buffer) => (out += d.toString()));
    child.on('error', () => {
      clearTimeout(timer);
      finish(null);
    });
    child.on('close', () => {
      clearTimeout(timer);
      const m = out.match(/version "([^"]+)"/);
      if (!m) return finish(null);
      const parts = m[1].split(/[.+_-]/);
      let major = parseInt(parts[0], 10);
      if (major === 1) major = parseInt(parts[1], 10);
      finish(Number.isFinite(major) ? { path: exe, major, version: m[1] } : null);
    });
  });
}

function candidates(extra: string[]): string[] {
  const list: string[] = extra.filter(Boolean);
  if (process.env.JAVA_HOME) list.push(path.join(process.env.JAVA_HOME, 'bin', 'java.exe'));
  list.push('java');
  const programFiles = process.env.ProgramFiles ?? 'C:\\Program Files';
  for (const vendor of ['Eclipse Adoptium', 'Java', 'Microsoft', 'Zulu', 'BellSoft', 'Amazon Corretto', 'Semeru']) {
    const root = path.join(programFiles, vendor);
    if (!fs.existsSync(root)) continue;
    for (const dir of fs.readdirSync(root)) {
      const exe = path.join(root, dir, 'bin', 'java.exe');
      if (fs.existsSync(exe)) list.push(exe);
    }
  }
  return [...new Set(list)];
}

/** Wykrywa zainstalowane Javy (JAVA_HOME, PATH, typowe katalogi producentów). */
export async function detectJava(extra: string[] = []): Promise<JavaInfo[]> {
  const probed = await Promise.all(candidates(extra).map(probeJava));
  const found = new Map<string, JavaInfo>();
  for (const j of probed) if (j) found.set(`${j.major}|${j.version}`, j);
  return [...found.values()].sort((a, b) => b.major - a.major);
}

/** Najmniejsza zainstalowana wersja >= wymaganej. */
export function pickJava(all: JavaInfo[], required: number): JavaInfo | null {
  const ok = all.filter((j) => j.major >= required).sort((a, b) => a.major - b.major);
  return ok[0] ?? null;
}
