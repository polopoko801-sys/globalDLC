import { useEffect, useState } from 'react';
import type { AppState, ProfileStatus, ProgressEvent } from '../../shared/types';
import { api, errText, fmtRam, loaderLabel } from '../api';
import type { Flash, Page } from '../App';
import { Icon } from '../icons';

interface Props {
  state: AppState;
  apply: (s: AppState) => void;
  progress: ProgressEvent | null;
  busy: boolean;
  setBusy: (b: boolean) => void;
  setPage: (p: Page) => void;
  onLogin: () => void;
  flash: Flash;
}


export function HomePage({ state, apply, progress, busy, setBusy, setPage, onLogin, flash }: Props) {
  const selected = state.profiles.find((p) => p.id === state.settings.selectedProfileId) ?? state.profiles[0];
  const [status, setStatus] = useState<ProfileStatus | null>(null);

  useEffect(() => {
    let alive = true;
    api
      .profileStatus(selected.id)
      .then((s) => alive && setStatus(s))
      .catch(() => alive && setStatus(null));
    return () => {
      alive = false;
    };
  }, [selected.id, selected.mcVersion, selected.loader, selected.javaPath, selected.ram, state.account, busy]);

  const play = async () => {
    if (!state.account && !state.settings.offlineMode) {
      onLogin();
      return;
    }
    setBusy(true);
    try {
      await api.play(selected.id);
    } catch (e) {
      flash('error', errText(e));
    } finally {
      setBusy(false);
    }
  };

  const okCount = status?.checks.filter((c) => c.ok).length ?? 0;
  const total = status?.checks.length ?? 4;
  const ready = !!status?.ready;

  return (
    <section
      className="home"
      onMouseMove={(e) => {
        const r = e.currentTarget.getBoundingClientRect();
        e.currentTarget.style.setProperty('--mx', ((e.clientX - r.left) / r.width - 0.5).toFixed(3));
        e.currentTarget.style.setProperty('--my', ((e.clientY - r.top) / r.height - 0.5).toFixed(3));
      }}
      onMouseLeave={(e) => {
        e.currentTarget.style.setProperty('--mx', '0');
        e.currentTarget.style.setProperty('--my', '0');
      }}
    >
      <div className="hero-left">
        <p className="greeting">cześć, graczu</p>
        <p className="lead">
          Wybierz profil, sprawdź Javę i wskakuj do gry. Fabric i mody zarządzasz w jednym miejscu.
        </p>

        <button className="play" onClick={play} disabled={busy}>
          <span className="play-label">
            {busy
              ? (progress?.stage ?? 'Przygotowuję…')
              : state.account || state.settings.offlineMode
                ? 'Graj teraz'
                : 'Zaloguj się, aby grać'}
          </span>
          <span className="play-dot">
            <Icon name="play" size={18} />
          </span>
          {busy && (
            <span className="play-bar">
              <i
                className={progress?.fraction == null ? 'indet' : ''}
                style={progress?.fraction != null ? { width: `${Math.round(progress.fraction * 100)}%` } : undefined}
              />
            </span>
          )}
        </button>

      </div>

      <div className="hero-right">
        <div className="stats">
          <button className="card stat" onClick={() => setPage('settings')}>
            <span className="stat-ico pink">
              <Icon name="chip" size={18} />
            </span>
            <span className="stat-value">{fmtRam(selected.ram)}</span>
            <span className="stat-label">Pamięć gry</span>
          </button>
          <button
            className="card stat"
            onClick={() => setPage('settings')}
            title={status?.checks.map((c) => `${c.ok ? '✓' : '✗'} ${c.label}`).join('\n')}
          >
            <span className="stat-ico green">
              <Icon name="check-circle" size={18} />
            </span>
            <span className="stat-value">
              {okCount}/{total}
            </span>
            <span className="stat-label">{ready ? 'Profil gotowy' : 'Do uzupełnienia'}</span>
          </button>
        </div>
      </div>
    </section>
  );
}

function VersionCard({ state, apply, setPage }: { state: AppState; apply: (s: AppState) => void; setPage: (p: Page) => void }) {
  const select = async (id: string) => apply(await api.selectProfile(id));
  return (
    <div className="card version-card">
      <header>
        <span className="ico orange">
          <Icon name="cube" size={16} />
        </span>
        <strong>Wersja gry</strong>
      </header>
      <ul>
        {state.profiles.map((p) => {
          const on = p.id === state.settings.selectedProfileId;
          return (
            <li key={p.id}>
              <button className={`row ${on ? 'on' : ''}`} onClick={() => select(p.id)}>
                <div>
                  <strong>{p.mcVersion}</strong>
                  <small>
                    {loaderLabel(p.loader)} · {p.note || p.name}
                  </small>
                </div>
                <span className={`radio ${on ? 'on' : ''}`}>{on && <Icon name="check" size={13} />}</span>
              </button>
            </li>
          );
        })}
      </ul>
      <button className="link-btn" onClick={() => setPage('settings')}>
        Zarządzaj profilami →
      </button>
    </div>
  );
}
