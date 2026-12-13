import { useEffect, useRef, useState, type PointerEvent as RPointerEvent } from 'react';

/**
 * Ciemny wybierak koloru zamiast systemowego okienka Chromium (białe, nie do ostylowania): kwadrat
 * nasycenie/jasność, suwak odcienia i pole HEX. Zmiany idą do onChange co klatkę podczas przeciągania.
 */

type Hsv = { h: number; s: number; v: number };

function hexToHsv(hex: string): Hsv {
  const m = /^#?([0-9a-f]{6})$/i.exec(hex.trim());
  const n = m ? parseInt(m[1], 16) : 0x6366f1;
  const r = ((n >> 16) & 255) / 255,
    g = ((n >> 8) & 255) / 255,
    b = (n & 255) / 255;
  const max = Math.max(r, g, b),
    min = Math.min(r, g, b),
    d = max - min;
  let h = 0;
  if (d) {
    if (max === r) h = ((g - b) / d) % 6;
    else if (max === g) h = (b - r) / d + 2;
    else h = (r - g) / d + 4;
    h *= 60;
    if (h < 0) h += 360;
  }
  return { h, s: max ? d / max : 0, v: max };
}

function hsvToHex({ h, s, v }: Hsv): string {
  const f = (n: number) => {
    const k = (n + h / 60) % 6;
    return Math.round((v - v * s * Math.max(0, Math.min(k, 4 - k, 1))) * 255);
  };
  return '#' + [f(5), f(3), f(1)].map((x) => x.toString(16).padStart(2, '0')).join('');
}

export function ColorPicker({ value, onChange, label }: { value: string; onChange: (hex: string) => void; label: string }) {
  const [open, setOpen] = useState(false);
  const [hsv, setHsv] = useState<Hsv>(() => hexToHsv(value));
  const [hex, setHex] = useState(value);
  const box = useRef<HTMLDivElement>(null);
  const frame = useRef(0);
  const pending = useRef<string | null>(null);

  // wartość z zewnątrz (np. „Domyślne” albo gotowy motyw) - tylko gdy to inny kolor niż nasz
  useEffect(() => {
    if (value.toLowerCase() !== hsvToHex(hsv).toLowerCase()) setHsv(hexToHsv(value));
    setHex(value);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [value]);

  useEffect(() => {
    if (!open) return;
    const down = (e: MouseEvent) => {
      if (box.current && !box.current.contains(e.target as Node)) setOpen(false);
    };
    const key = (e: KeyboardEvent) => e.key === 'Escape' && setOpen(false);
    document.addEventListener('mousedown', down);
    document.addEventListener('keydown', key);
    return () => {
      document.removeEventListener('mousedown', down);
      document.removeEventListener('keydown', key);
    };
  }, [open]);

  const emit = (next: Hsv) => {
    setHsv(next);
    const h = hsvToHex(next);
    setHex(h);
    pending.current = h;
    if (!frame.current) {
      frame.current = requestAnimationFrame(() => {
        frame.current = 0;
        if (pending.current) onChange(pending.current);
      });
    }
  };

  const drag = (el: HTMLElement, e: RPointerEvent, apply: (x: number, y: number) => void) => {
    const move = (cx: number, cy: number) => {
      const r = el.getBoundingClientRect();
      apply(Math.min(1, Math.max(0, (cx - r.left) / r.width)), Math.min(1, Math.max(0, (cy - r.top) / r.height)));
    };
    move(e.clientX, e.clientY);
    el.setPointerCapture(e.pointerId);
    const onMove = (ev: PointerEvent) => move(ev.clientX, ev.clientY);
    const onUp = () => {
      el.removeEventListener('pointermove', onMove);
      el.removeEventListener('pointerup', onUp);
    };
    el.addEventListener('pointermove', onMove);
    el.addEventListener('pointerup', onUp);
  };

  const current = hsvToHex(hsv);
  const hue = hsvToHex({ h: hsv.h, s: 1, v: 1 });

  return (
    <div className={`cp ${open ? 'open' : ''}`} ref={box}>
      <button type="button" className="cp-btn" onClick={() => setOpen((o) => !o)}>
        <span className="cp-chip" style={{ background: current }} />
        <span>{label}</span>
      </button>
      {open && (
        <div className="cp-pop">
          <div
            className="cp-sv"
            style={{ background: hue }}
            onPointerDown={(e) => drag(e.currentTarget, e, (x, y) => emit({ ...hsv, s: x, v: 1 - y }))}
          >
            <i style={{ left: `${hsv.s * 100}%`, top: `${(1 - hsv.v) * 100}%`, background: current }} />
          </div>
          <div className="cp-hue" onPointerDown={(e) => drag(e.currentTarget, e, (x) => emit({ ...hsv, h: Math.min(359.9, x * 360) }))}>
            <i style={{ left: `${(hsv.h / 360) * 100}%`, background: hue }} />
          </div>
          <div className="cp-row">
            <span className="cp-prev" style={{ background: current }} />
            <input
              className="mono"
              value={hex}
              spellCheck={false}
              maxLength={7}
              onChange={(e) => {
                const v = e.target.value.startsWith('#') ? e.target.value : '#' + e.target.value;
                setHex(v);
                if (/^#[0-9a-f]{6}$/i.test(v)) {
                  setHsv(hexToHsv(v));
                  onChange(v.toLowerCase());
                }
              }}
            />
          </div>
        </div>
      )}
    </div>
  );
}
