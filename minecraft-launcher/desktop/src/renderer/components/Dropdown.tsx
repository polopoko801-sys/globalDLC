import { useEffect, useLayoutEffect, useRef, useState, type KeyboardEvent, type ReactNode } from 'react';
import { Icon } from '../icons';

export interface DropdownOption<T extends string> {
  value: T;
  label: string;
  /** Mały znaczek po prawej (np. „GlobalDLC” przy wspieranych wersjach). */
  badge?: string;
  hint?: string;
}

interface Props<T extends string> {
  value: T;
  options: DropdownOption<T>[];
  onChange: (value: T) => void;
  icon?: ReactNode;
}

/**
 * Lista rozwijana w stylu launchera zamiast systemowego &lt;select&gt; (niebieskie podświetlenie Windowsa):
 * ciemny panel z animacją, akcent na zaznaczonej pozycji, własny pasek przewijania, strzałki/Enter/Esc.
 */
export function Dropdown<T extends string>({ value, options, onChange, icon }: Props<T>) {
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(0);
  // lista zostaje w DOM, dopóki nie skończy się animacja zamykania
  const [shown, setShown] = useState(false);
  useEffect(() => {
    if (open) setShown(true);
  }, [open]);
  const box = useRef<HTMLDivElement>(null);
  const list = useRef<HTMLUListElement>(null);
  const current = options.find((o) => o.value === value);

  useEffect(() => {
    if (!open) return;
    const down = (e: MouseEvent) => {
      if (box.current && !box.current.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener('mousedown', down);
    return () => document.removeEventListener('mousedown', down);
  }, [open]);

  // po otwarciu: wybrana pozycja na środku listy
  useLayoutEffect(() => {
    if (!open) return;
    const i = Math.max(0, options.findIndex((o) => o.value === value));
    setActive(i);
    const el = list.current?.children[i] as HTMLElement | undefined;
    if (el && list.current) list.current.scrollTop = el.offsetTop - list.current.clientHeight / 2 + el.offsetHeight / 2;
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open]);

  const pick = (i: number) => {
    const o = options[i];
    if (o) onChange(o.value);
    setOpen(false);
  };

  const key = (e: KeyboardEvent) => {
    if (!open) {
      if (e.key === 'ArrowDown' || e.key === 'Enter' || e.key === ' ') {
        e.preventDefault();
        setOpen(true);
      }
      return;
    }
    if (e.key === 'Escape') setOpen(false);
    else if (e.key === 'Enter') pick(active);
    else if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault();
      const n = Math.min(options.length - 1, Math.max(0, active + (e.key === 'ArrowDown' ? 1 : -1)));
      setActive(n);
      (list.current?.children[n] as HTMLElement | undefined)?.scrollIntoView({ block: 'nearest' });
    }
  };

  return (
    <div className={`dd ${open ? 'open' : ''}`} ref={box}>
      <button type="button" className="dd-btn" onClick={() => setOpen((o) => !o)} onKeyDown={key}>
        {icon && <span className="dd-ico">{icon}</span>}
        <span className="dd-value">{current?.label ?? value}</span>
        {current?.badge && <span className="dd-badge">{current.badge}</span>}
        <span className="dd-chev">
          <Icon name="chevron" size={13} />
        </span>
      </button>
      {(open || shown) && (
        <ul
          className={`dd-list ${open ? '' : 'closing'}`}
          ref={list}
          role="listbox"
          onAnimationEnd={(e) => {
            if (!open && e.target === e.currentTarget) setShown(false);
          }}
        >
          {options.map((o, i) => (
            <li
              key={o.value}
              role="option"
              aria-selected={o.value === value}
              className={`${o.value === value ? 'sel' : ''} ${i === active ? 'act' : ''}`}
              onMouseEnter={() => setActive(i)}
              onMouseDown={(e) => {
                e.preventDefault();
                if (open) pick(i);
              }}
            >
              <span className="dd-label">
                {o.label}
                {o.hint && <small>{o.hint}</small>}
              </span>
              {o.badge && <span className="dd-badge">{o.badge}</span>}
              {o.value === value && (
                <span className="dd-check">
                  <Icon name="check" size={12} />
                </span>
              )}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
