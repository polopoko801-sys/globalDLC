import { useEffect, useState, type ReactNode } from 'react';
import type { Settings, UpdateInfo } from '../../shared/types';
import { api, errText } from '../api';
import { Icon, Logo } from '../icons';
import type { Flash } from '../App';
import { ThemePicker } from './ThemePicker';

interface Props {
  maximized: boolean;
  onControl: (a: 'minimize' | 'maximize' | 'close') => void;
  settings: Settings;
  onPatch: (patch: Partial<Settings>) => void;
  flash: Flash;
  /** Środek paska (np. przełącznik zakładek). */
  children?: ReactNode;
}

export function TopBar({ maximized, onControl, settings, onPatch, flash, children }: Props) {
  const [update, setUpdate] = useState<UpdateInfo | null>(null);
  const [picker, setPicker] = useState(false);
  const [leaving, setLeaving] = useState(false);

  // Zamknięcie najpierw odgrywa animację, dopiero potem odmontowuje panel.
  const closePicker = () => {
    if (leaving) return;
    setLeaving(true);
    window.setTimeout(() => {
      setPicker(false);
      setLeaving(false);
    }, 220);
  };

  useEffect(() => {
    api
      .checkUpdate()
      .then(setUpdate)
      .catch((e) => flash('error', errText(e)));
  }, [flash]);

  const updateText = update?.status === 'available' ? `Dostępna wersja ${update.latest}` : 'Masz aktualną wersję';

  return (
    <header className="topbar">
      <div className="left">
        <div className="brand">
          <Logo />
          <span>GlobalDLCLauncher</span>
        </div>
        <div className="pop-anchor">
          <button
            className={`icon-btn ${picker ? 'on' : ''}`}
            onClick={() => (picker ? closePicker() : setPicker(true))}
            title="Kolory i tło"
          >
            <Icon name="palette" size={16} />
          </button>
          {picker && (
            <ThemePicker settings={settings} onChange={onPatch} onClose={closePicker} leaving={leaving} />
          )}
        </div>
      </div>

      {children}

      <div className="topright">
        {update && (update.status === 'available' || update.status === 'current') && (
          <button
            className={`update-pill ${update.status}`}
            onClick={() => update.status === 'available' && update.url && api.openExternal(update.url)}
            title={update.message}
          >
            <Icon name="check" size={13} />
            {updateText}
          </button>
        )}
        <div className="win-controls">
          <button className="win-btn" onClick={() => onControl('minimize')} title="Minimalizuj">
            <Icon name="min" size={14} />
          </button>
          <button className="win-btn" onClick={() => onControl('maximize')} title={maximized ? 'Przywróć' : 'Maksymalizuj'}>
            <Icon name="max" size={12} />
          </button>
          <button className="win-btn close" onClick={() => onControl('close')} title="Zamknij">
            <Icon name="close" size={14} />
          </button>
        </div>
      </div>
    </header>
  );
}
