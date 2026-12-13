import { useEffect, useState } from 'react';
import type { AppState, ClientUpdateInfo, ProfileStatus, ProgressEvent } from '../../shared/types';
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

  // Czy gra z tego profilu działa: wtedy duży przycisk zamienia się w „Wyłącz grę”.
  const [running, setRunning] = useState<string[]>([]);
  const [stopping, setStopping] = useState(false);
  useEffect(() => {
    api.runningGames().then(setRunning).catch(() => setRunning([]));
    return api.onGame((e) => {
      setRunning((r) => (e.type === 'started' ? [...new Set([...r, e.profileId])] : r.filter((x) => x !== e.profileId)));
      if (e.type !== 'started') setStopping(false);
    });
  }, []);
  const isRunning = running.includes(selected.id);

  const stop = async () => {
    setStopping(true);
    try {
      if (!(await api.stopGame(selected.id))) setStopping(false);
    } catch (e) {
      setStopping(false);
      flash('error', errText(e));
    }
  };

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

  // liczba włączonych modów do kafelka „Mody”
  const [mods, setMods] = useState<number | null>(null);
  useEffect(() => {
    let alive = true;
    api
      .listMods(selected.id)
      .then((l) => alive && setMods(l.filter((m) => m.enabled).length))
      .catch(() => alive && setMods(null));
    return () => {
      alive = false;
    };
  }, [selected.id, busy]);

  const instance = `${state.settings.gameRoot}\\instances\\${selected.id}`;
  const open = (p: string) => api.openPath(p).catch(() => flash('error', 'Ten folder jeszcze nie istnieje — pojawi się po pierwszym uruchomieniu gry.'));
  const nick = state.account?.name ?? (state.settings.offlineMode ? 'GraczTest' : 'graczu');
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
        <p className="greeting">cześć, {nick}</p>
        <h1 className="home-title">
          Global<span>DLC</span>
        </h1>
        <p className="lead">Klient GlobalDLC na Fabric — wybierz wersję po prawej i wskakuj do gry.</p>

        <button className={`play ${isRunning ? 'running' : ''}`} onClick={isRunning ? stop : play} disabled={busy || stopping}>
          <span className="play-label">
            {isRunning
              ? stopping
                ? 'Zamykam grę…'
                : 'Wyłącz grę'
              : busy
              ? (progress?.stage ?? 'Przygotowuję…')
              : state.account || state.settings.offlineMode
                ? 'Graj teraz'
                : 'Zaloguj się, aby grać'}
          </span>
          <span className="play-dot">
            <Icon name={isRunning ? 'stop' : 'play'} size={18} />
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

        <div className="play-meta">
          <span>
            <Icon name="cube" size={13} /> {selected.mcVersion}
          </span>
          <span>
            <Icon name="puzzle" size={13} /> {loaderLabel(selected.loader)}
          </span>
          <span>
            <Icon name="chip" size={13} /> {fmtRam(selected.ram)}
          </span>
          <span className={ready ? 'ok' : 'warn'}>
            <i /> {status == null ? 'Sprawdzam…' : ready ? 'Gotowe do gry' : 'Pobierze brakujące pliki'}
          </span>
        </div>

        <div className="quick">
          <button className="card quick-tile" onClick={() => setPage('mods')}>
            <span className="qt-ico violet">
              <Icon name="puzzle" size={17} />
            </span>
            <span className="qt-text">
              <strong>Mody</strong>
              <small>{mods == null ? 'Zarządzaj modami' : `${mods} ${mods === 1 ? 'włączony' : mods % 10 >= 2 && mods % 10 <= 4 && (mods % 100 < 12 || mods % 100 > 14) ? 'włączone' : 'włączonych'}`}</small>
            </span>
          </button>
          <button className="card quick-tile" onClick={() => open(instance)}>
            <span className="qt-ico blue">
              <Icon name="folder" size={17} />
            </span>
            <span className="qt-text">
              <strong>Folder gry</strong>
              <small>Światy i ustawienia</small>
            </span>
          </button>
        </div>
      </div>

      <div className="hero-right">
        <AccountCard state={state} setPage={setPage} onLogin={onLogin} />
        <VersionCard state={state} apply={apply} setPage={setPage} />
        <UpdatesCard ready={status?.ready ?? null} busyGame={busy || isRunning} flash={flash} />
      </div>
    </section>
  );
}

/**
 * „Aktualizacje”: czy klient GlobalDLC jest najnowszy i czy pliki gry są pobrane. Gdy jest nowszy klient -
 * przycisk „Aktualizuj” pobiera go i podmienia w modach profilu (z paskiem postępu).
 */
function UpdatesCard({ ready, busyGame, flash }: { ready: boolean | null; busyGame: boolean; flash: Flash }) {
  const [info, setInfo] = useState<ClientUpdateInfo | null>(null);
  const [working, setWorking] = useState(false);
  const [fraction, setFraction] = useState<number | null>(null);

  useEffect(() => {
    const check = () => api.checkClientUpdate().then(setInfo).catch(() => setInfo(null));
    check();
    const t = window.setInterval(check, 60_000);
    const off = api.onClientProgress(setFraction);
    window.addEventListener('focus', check);
    return () => {
      window.clearInterval(t);
      window.removeEventListener('focus', check);
      off();
    };
  }, []);

  const update = async () => {
    setWorking(true);
    setFraction(0);
    try {
      const r = await api.downloadClientUpdate();
      setInfo(r);
      flash('ok', r.message);
      setInfo(await api.checkClientUpdate());
    } catch (e) {
      flash('error', errText(e));
    } finally {
      setWorking(false);
      setFraction(null);
    }
  };

  const available = info?.status === 'available';
  const clientText = info == null
    ? 'sprawdzam…'
    : available
      ? `${info.installed ?? 'stara'} → ${info.latest ?? 'nowa'}`
      : info.installed ?? 'aktualny';
  const pct = fraction == null ? null : Math.round(fraction * 100);

  return (
    <div className="card upd-card">
      <strong className="upd-title">Aktualizacje</strong>
      <div className="upd-row">
        <span>Klient GlobalDLC</span>
        <span className={available ? 'upd-new' : 'upd-val'}>{clientText}</span>
      </div>
      <div className="upd-row">
        <span>Pliki gry</span>
        <span className="upd-val">{ready == null ? 'sprawdzam…' : ready ? 'pobrane' : 'pobiorą się przy starcie'}</span>
      </div>
      {available ? (
        <button className="upd-btn" onClick={update} disabled={working || busyGame}>
          {working ? `Aktualizuję${pct != null ? ` ${pct}%` : '…'}` : busyGame ? 'Wyłącz grę, żeby zaktualizować' : 'Aktualizuj'}
          {working && pct != null && <i style={{ width: `${pct}%` }} />}
        </button>
      ) : (
        info && <p className="upd-note">Masz najnowszą wersję.</p>
      )}
    </div>
  );
}

/** Głowa skina gracza (z warstwą czapki) z mc-heads.net; bez sieci albo bez konta — pierwsza litera nicku. */
function Head({ id, letter, on }: { id?: string; letter: string; on: boolean }) {
  const [failed, setFailed] = useState(false);
  useEffect(() => setFailed(false), [id]);
  if (!id || failed) {
    return <span className={`acc-avatar ${on ? 'on' : ''}`}>{letter.charAt(0).toUpperCase()}</span>;
  }
  return (
    <span className="acc-avatar head">
      <img src={`https://mc-heads.net/avatar/${encodeURIComponent(id)}/64`} alt="" draggable={false} onError={() => setFailed(true)} />
    </span>
  );
}

/** Konto nad wersją gry: kto gra (albo tryb offline), z szybkim logowaniem, gdy nikt nie jest zalogowany. */
function AccountCard({ state, setPage, onLogin }: { state: AppState; setPage: (p: Page) => void; onLogin: () => void }) {
  const acc = state.account;
  const offline = !acc && state.settings.offlineMode;
  const name = acc?.name ?? (offline ? 'GraczTest' : 'Niezalogowany');
  const sub = acc ? 'Konto Microsoft' : offline ? 'Gra offline' : 'Zaloguj się, aby grać';
  return (
    <div className="card account-card">
      <Head id={acc ? acc.uuid.replace(/-/g, '') : offline ? 'MHF_Steve' : undefined} letter={name} on={!!acc} />
      <div className="acc-text">
        <strong>{name}</strong>
        <small>{sub}</small>
      </div>
      {acc || offline || !state.loginReady ? (
        <button className="link-btn" onClick={() => setPage('settings')}>
          Konto →
        </button>
      ) : (
        <button className="btn primary small-btn" onClick={onLogin}>
          Zaloguj
        </button>
      )}
    </div>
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
