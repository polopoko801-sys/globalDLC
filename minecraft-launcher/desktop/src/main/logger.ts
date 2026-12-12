import { app } from 'electron';
import fs from 'node:fs';
import path from 'node:path';

export type LogLevel = 'INFO' | 'WARN' | 'ERROR';

const MAX_LINES = 800;
const buffer: string[] = [];
const listeners = new Set<(line: string) => void>();

export function logFilePath(): string {
  return path.join(app.getPath('userData'), 'logs', 'launcher.log');
}

/** Zapisuje wpis do pliku logu, bufora w pamięci i do nasłuchujących (UI). */
export function log(level: LogLevel, message: string): void {
  const time = new Date().toLocaleTimeString('pl-PL');
  const line = `${time} ${level.padEnd(5)} ${message}`;
  buffer.push(line);
  if (buffer.length > MAX_LINES) buffer.shift();
  try {
    const file = logFilePath();
    fs.mkdirSync(path.dirname(file), { recursive: true });
    fs.appendFileSync(file, `${new Date().toISOString()} ${level} ${message}\n`);
  } catch {
    // Brak możliwości zapisu logu nie może wywrócić launchera.
  }
  for (const fn of listeners) fn(line);
}

export function recentLogs(count = 300): string[] {
  return buffer.slice(-count);
}

export function onLog(fn: (line: string) => void): () => void {
  listeners.add(fn);
  return () => {
    listeners.delete(fn);
  };
}
