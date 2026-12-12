/** Dostęp do API z procesu głównego (przez preload). */
export const api = window.launcher;

/** Czytelny komunikat z błędu IPC (usuwa prefiks Electrona). */
export function errText(e: unknown): string {
  const raw = e instanceof Error ? e.message : String(e);
  return raw.replace(/^Error invoking remote method '[^']+': (Error: )?/, '');
}

export function fmtRam(mb: number): string {
  if (mb < 1024) return `${mb} MB`;
  const gb = mb / 1024;
  return `${Number.isInteger(gb) ? gb : gb.toFixed(1)} GB`;
}

export function loaderLabel(loader: string): string {
  return loader === 'fabric' ? 'Fabric' : 'Vanilla';
}
