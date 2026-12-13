import { useEffect, useLayoutEffect, useRef, useState, type CSSProperties, type RefObject } from 'react';
import { ColorPicker } from './ColorPicker';
import type { Background, Settings } from '../../shared/types';

const BACKGROUNDS: { id: Background; label: string; a: string; b: string }[] = [
  { id: 'nebula', label: 'Kosmos', a: '#0b0519', b: '#7c3aed' },
  { id: 'galaxy', label: 'Galaktyka', a: '#05060f', b: '#93c5fd' },
  { id: 'blackhole', label: 'Czarna dziura', a: '#050307', b: '#f97316' },
  { id: 'orion', label: 'Mgławica', a: '#12061a', b: '#ec4899' },
  { id: 'blobs', label: 'Plamy', a: '#7c3aed', b: '#f472b6' },
  { id: 'mesh', label: 'Kolory', a: '#06b6d4', b: '#f59e0b' },
];

const ACCENTS: { label: string; a: string; b: string }[] = [
  { label: 'Cyjan', a: '#22d3ee', b: '#6366f1' },
  { label: 'Zieleń', a: '#4ade80', b: '#16a34a' },
  { label: 'Róż', a: '#f472b6', b: '#a855f7' },
  { label: 'Bursztyn', a: '#fbbf24', b: '#f97316' },
  { label: 'Błękit', a: '#60a5fa', b: '#2563eb' },
];

/**
 * Podświetlenie, które przejeżdża pod klikniętym elementem zamiast przeskakiwać: mierzy zaznaczony przycisk
 * (data-on) w kontenerze i ustawia się na jego pozycji, a CSS animuje przesunięcie ze sprężystym dociągnięciem.
 */
function useSlider(box: RefObject<HTMLDivElement>, deps: unknown[]): CSSProperties {
  const [style, setStyle] = useState<CSSProperties>({ opacity: 0 });
  const first = useRef(true);
  useLayoutEffect(() => {
    const el = box.current?.querySelector<HTMLElement>('[data-on="true"]');
    if (!el) {
      setStyle((st) => ({ ...st, opacity: 0 }));
      return;
    }
    setStyle({
      opacity: 1,
      transform: `translate(${el.offsetLeft}px, ${el.offsetTop}px)`,
      width: el.offsetWidth,
      height: el.offsetHeight,
      // pierwsze ustawienie bez animacji, żeby po otwarciu panelu nie wjeżdżało z rogu
      transition: first.current ? 'none' : undefined,
    });
    first.current = false;
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps);
  return style;
}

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
  const bgBox = useRef<HTMLDivElement>(null);
  const swBox = useRef<HTMLDivElement>(null);
  const bgSlide = useSlider(bgBox, [settings.background]);
  const swSlide = useSlider(swBox, [settings.accentA, settings.accentB]);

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
      <div className="pop-bg" ref={bgBox}>
        <i className="pop-slider" style={bgSlide} aria-hidden="true" />
        {BACKGROUNDS.map((b) => (
          <button
            key={b.id}
            data-on={settings.background === b.id}
            className={`pop-bg-btn ${settings.background === b.id ? 'on' : ''}`}
            onClick={() => onChange({ background: b.id })}
          >
            <span style={{ background: `linear-gradient(135deg, ${b.a}, ${b.b})` }} />
            {b.label}
          </button>
        ))}
      </div>

      <h4>Kolor akcentu</h4>
      <div className="pop-swatches" ref={swBox}>
        <i className="swatch-ring" style={swSlide} aria-hidden="true" />
        {ACCENTS.map((c) => {
          const on = settings.accentA === c.a && settings.accentB === c.b;
          return (
            <button
              key={c.label}
              title={c.label}
              data-on={on}
              className={`swatch ${on ? 'on' : ''}`}
              style={{ background: `linear-gradient(145deg, ${c.a}, ${c.b})` }}
              onClick={() => onChange({ accentA: c.a, accentB: c.b })}
            />
          );
        })}
      </div>

      <h4>Własne kolory</h4>
      <div className="pop-custom">
        <ColorPicker label="Start" value={settings.accentA} onChange={(v) => onChange({ accentA: v })} />
        <ColorPicker label="Koniec" value={settings.accentB} onChange={(v) => onChange({ accentB: v })} />
        <button className="btn ghost small-btn" onClick={() => onChange({ accentA: '#22d3ee', accentB: '#6366f1' })}>
          Domyślne
        </button>
      </div>
    </div>
  );
}
