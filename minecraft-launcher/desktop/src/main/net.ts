import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';

const USER_AGENT = 'GlobalDLC-Launcher/1.0';

export interface JsonResponse {
  ok: boolean;
  status: number;
  json: any;
}

/** fetch + parsowanie JSON bez rzucania na kodach błędu (potrzebne przy OAuth/Xbox). */
export async function requestJson(url: string, init: RequestInit = {}): Promise<JsonResponse> {
  const headers = { 'User-Agent': USER_AGENT, ...(init.headers as Record<string, string> | undefined) };
  const res = await fetch(url, { ...init, headers });
  const text = await res.text();
  let json: any = {};
  try {
    json = text ? JSON.parse(text) : {};
  } catch {
    json = { raw: text };
  }
  return { ok: res.ok, status: res.status, json };
}

export async function fetchJson<T = any>(url: string): Promise<T> {
  const r = await requestJson(url);
  if (!r.ok) throw new Error(`HTTP ${r.status} przy pobieraniu ${url}`);
  return r.json as T;
}

export function sha1(buf: Buffer): string {
  return crypto.createHash('sha1').update(buf).digest('hex');
}

function sha1OfFile(file: string): string {
  return sha1(fs.readFileSync(file));
}

interface DownloadOpts {
  sha1?: string;
  size?: number;
}

function isValid(file: string, opts: DownloadOpts): boolean {
  if (!fs.existsSync(file)) return false;
  if (opts.sha1) return sha1OfFile(file) === opts.sha1;
  if (opts.size !== undefined) return fs.statSync(file).size === opts.size;
  return true;
}

/** Pobiera plik (z ponowieniami). Jeśli plik już istnieje i jest poprawny, nic nie robi. */
export async function downloadFile(url: string, dest: string, opts: DownloadOpts = {}): Promise<void> {
  if (isValid(dest, opts)) return;
  fs.mkdirSync(path.dirname(dest), { recursive: true });
  let lastError: unknown = null;
  for (let attempt = 1; attempt <= 3; attempt++) {
    try {
      const res = await fetch(url, { headers: { 'User-Agent': USER_AGENT } });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const buf = Buffer.from(await res.arrayBuffer());
      if (opts.sha1 && sha1(buf) !== opts.sha1) throw new Error('niezgodna suma SHA-1');
      if (opts.size !== undefined && buf.length !== opts.size) throw new Error('niezgodny rozmiar pliku');
      const tmp = `${dest}.part`;
      fs.writeFileSync(tmp, buf);
      fs.renameSync(tmp, dest);
      return;
    } catch (e) {
      lastError = e;
    }
  }
  throw new Error(`Nie udało się pobrać ${url} (${String(lastError)})`);
}

/** Uruchamia `worker` dla każdego elementu z maksymalnie `limit` równoległymi zadaniami. */
export async function pool<T>(items: T[], limit: number, worker: (item: T) => Promise<void>): Promise<void> {
  let next = 0;
  const runners = Array.from({ length: Math.min(limit, items.length) }, async () => {
    while (next < items.length) {
      const item = items[next++];
      await worker(item);
    }
  });
  await Promise.all(runners);
}
