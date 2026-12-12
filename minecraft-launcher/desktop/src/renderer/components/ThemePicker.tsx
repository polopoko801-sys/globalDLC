import { useEffect, useRef } from 'react';
import type { Background, Settings } from '../../shared/types';

const BACKGROUNDS: { id: Background; label: string; a: string; b: string }[] = [
  { id: 'night', label: 'Noc', a: '#0b1430', b: '#2b3f8a' },
  { id: 'natural', label: 'Natural', a: '#0e3b36', b: '#17405e' },
  { id: 'sunset', label: 'Zachód', a: '#2b1840', b: '#e0706a' },
  { id: 'ember', label: 'Żar', a: '#2a1208', b: '#9a3412' },
];

const ACCENTS: { label: string; a: string; b: string }[] = [
  { label: 'Cyjan', a: '#22d3ee', b: '#6366f1' },
  { label: 'Zieleń', a: '#4ade80', b: '#16a34a' },
  { label: 'Róż', a: '#f472b6', b: '#a855f7' },
  { label: 'Bursztyn', a: '#fbbf24', b: '#f97316' },
  { label: 'Błękit', a: '#60a5fa', b: '#2563eb' },
];

interface Props {
  settings: Settings;
  onChange: (patch: Partial<Settings>) => void;
  onClose: () => void;
  /** Gdy true, panel odgrywa animację zamykania (sterowane przez TopBar). */
  leaving?: boolean;
}

/** Popover: tło, gotowe akcenty i własne kolory gradientu. Zmiany działają od razu. */
export function ThemePicker({ settings, onChange, onClose, leaving = false }: Props) {
  const ref = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const down = (e: MouseEvent) => {
      const target = e.target as HTMLElement;
      // Klik w przycisk palety (.pop-anchor) sam przełącza panel — nie zamykamy tu, żeby nie otworzył się ponownie.
      if (ref.current && !ref.current.contains(target) && !target.closest('.pop-anchor')) onClose();
    };
    const key = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    document.addEventListener('mousedown', down);
    document.addEventListener('keydown', key);
    return () => {
      document.removeEventListener('mousedown', down);
      document.removeEventListener('keydown', key);
    };
  }, [onClose]);

  return (
    <div className={`theme-pop card ${leaving ? 'leaving' : ''}`} ref={ref} role="dialog" aria-label="Kolory launchera">
      <h4>Tło</h4>
      <div className="pop-bg">
        {BACKGROUNDS.map((b) => (
          <button
            key={b.id}
            className={`pop-bg-btn ${settings.background === b.id ? 'on' : ''}`}
            onClick={() => onChange({ background: b.id })}
          >
            <span style={{ background: `linear-gradient(135deg, ${b.a}, ${b.b})` }} />
            {b.label}
          </button>
        ))}
      </div>

      <h4>Kolor akcentu</h4>
      <div className="pop-swatches">
        {ACCENTS.map((c) => {
          const on = settings.accentA === c.a && settings.accentB === c.b;
          return (
            <button
              key={c.label}
              title={c.label}
              className={`swatch ${on ? 'on' : ''}`}
              style={{ background: `linear-gradient(145deg, ${c.a}, ${c.b})` }}
              onClick={() => onChange({ accentA: c.a, accentB: c.b })}
            />
          );
        })}
      </div>

      <h4>Własne kolory</h4>
      <div className="pop-custom">
        <label>
          Start
          <input type="color" value={settings.accentA} onChange={(e) => onChange({ accentA: e.target.value })} />
        </label>
        <label>
          Koniec
          <input type="color" value={settings.accentB} onChange={(e) => onChange({ accentB: e.target.value })} />
        </label>
        <button className="btn ghost small-btn" onClick={() => onChange({ accentA: '#22d3ee', accentB: '#6366f1' })}>
          Domyślne
        </button>
      </div>
    </div>
  );
}
