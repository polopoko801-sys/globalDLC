import { useLayoutEffect, useRef, useState } from 'react';
import { Icon, type IconName } from '../icons';
import type { Page } from '../App';

interface Props {
  page: Page;
  setPage: (p: Page) => void;
  disabledMods: number;
}

const TABS: { id: Page; label: string; icon: IconName; tone: string }[] = [
  { id: 'home', label: 'Graj', icon: 'rocket', tone: 'green' },
  { id: 'mods', label: 'Mody', icon: 'cube', tone: 'purple' },
  { id: 'settings', label: 'Ustawienia', icon: 'sliders', tone: 'gray' },
];

/** Przełącznik zakładek na dole okna; wskaźnik aktywnej zakładki przesuwa się płynnie. */
export function BottomTabs({ page, setPage, disabledMods }: Props) {
  const tabRefs = useRef<Partial<Record<Page, HTMLButtonElement | null>>>({});
  const [ind, setInd] = useState({ left: 0, width: 0, ready: false });

  useLayoutEffect(() => {
    const measure = () => {
      const el = tabRefs.current[page];
      if (el) setInd({ left: el.offsetLeft, width: el.offsetWidth, ready: true });
    };
    measure();
    window.addEventListener('resize', measure);
    return () => window.removeEventListener('resize', measure);
  }, [page]);

  return (
    <div className="dock">
      <nav className="tabs" aria-label="Główna nawigacja">
        <span
          className={`tab-indicator ${ind.ready ? 'ready' : ''}`}
          style={{ transform: `translateX(${ind.left}px)`, width: ind.width }}
          aria-hidden="true"
        />
        {TABS.map((t) => (
          <button
            key={t.id}
            ref={(el) => {
              tabRefs.current[t.id] = el;
            }}
            className={`tab ${page === t.id ? 'active' : ''}`}
            onClick={() => setPage(t.id)}
          >
            <span className={`tab-ico ${t.tone}`}>
              <Icon name={t.icon} size={14} />
            </span>
            {t.label}
            {t.id === 'mods' && disabledMods > 0 && <span className="badge">{disabledMods}</span>}
          </button>
        ))}
      </nav>
    </div>
  );
}
