import { useCallback, useEffect, useRef, useState, type CSSProperties } from 'react';
import type { AppState, Background, DeviceCode, ProgressEvent, Settings } from '../shared/types';
import { api, errText } from './api';
import { TopBar } from './components/TopBar';
import { BottomTabs } from './components/BottomTabs';
import { ConfirmHost } from './components/ConfirmDialog';
import { EmptyProfiles } from './components/EmptyProfiles';
import { HomePage } from './pages/HomePage';
import { ModsPage } from './pages/ModsPage';
import { SettingsPage } from './pages/SettingsPage';

export type Page = 'home' | 'mods' | 'settings';
export type Flash = (kind: 'ok' | 'error' | 'info', text: string) => void;

export default function App() {
  const [state, setState] = useState<AppState | null>(null);
  const [page, setPage] = useState<Page>('home');
  const [progress, setProgress] = useState<ProgressEvent | null>(null);
  const [device, setDevice] = useState<DeviceCode | null>(null);
  const [maximized, setMaximized] = useState(false);
  const [busy, setBusy] = useState(false);
  const [disabledMods, setDisabledMods] = useState(0);
  const [toast, setToast] = useState<{ kind: 'ok' | 'error' | 'info'; text: string } | null>(null);

  const flash = useCallback<Flash>((kind, text) => {
    setToast({ kind, text });
    window.setTimeout(() => setToast((t) => (t && t.text === text ? null : t)), 6000);
  }, []);

  useEffect(() => {
    api.getState().then(setState).catch((e) => flash('error', errText(e)));
    const offs = [
      api.onProgress(setProgress),
      api.onAuthCode(setDevice),
      api.onMaximized(setMaximized),
      api.onGame((e) =>
        e.type === 'started'
          ? flash('ok', 'Minecraft uruchomiony')
          : flash('info', `Minecraft zakończył działanie (kod ${e.code ?? 'nieznany'})`),
      ),
    ];
    return () => offs.forEach((off) => off());
  }, [flash]);

  const selectedId = state?.settings.selectedProfileId ?? '';
  useEffect(() => {
    if (!selectedId) return;
    api
      .listMods(selectedId)
      .then((m) => setDisabledMods(m.filter((x) => !x.enabled).length))
      .catch(() => setDisabledMods(0));
  }, [selectedId, page]);

  const login = useCallback(async () => {
    try {
      const s = await api.login();
      setState(s);
      flash('ok', `Zalogowano jako ${s.account?.name ?? ''}`);
    } catch (e) {
      flash('error', errText(e));
    }
  }, [flash]);

  // Kolory akcentu z ustawień → zmienne CSS (używane przez przyciski, nagłówek i suwaki).
  const accentA = state?.settings.accentA;
  const accentB = state?.settings.accentB;
  useEffect(() => {
    if (!accentA || !accentB) return;
    const style = document.documentElement.style;
    style.setProperty('--acc-a', accentA);
    style.setProperty('--acc-b', accentB);
  }, [accentA, accentB]);

  // Zmiana tapety: nowa wylewa się kołem od miejsca kliknięcia (warstwa pod treścią), dopiero potem okno
  // przełącza swoją klasę. Akcent przechodzi płynnie sam (zarejestrowane zmienne CSS).
  const pointer = useRef({ x: window.innerWidth / 2, y: 60 });
  useEffect(() => {
    const down = (e: PointerEvent) => (pointer.current = { x: e.clientX, y: e.clientY });
    window.addEventListener('pointerdown', down, true);
    return () => window.removeEventListener('pointerdown', down, true);
  }, []);
  const bg = state?.settings.background;
  const [shownBg, setShownBg] = useState(bg);
  const [reveal, setReveal] = useState<{ bg: Background; x: number; y: number; key: number } | null>(null);
  useEffect(() => {
    if (!bg) return;
    if (!shownBg || window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
      setShownBg(bg);
      return;
    }
    if (bg === shownBg && !reveal) return;
    if (reveal && reveal.bg === bg) return;
    if (reveal) setShownBg(reveal.bg); // kolejny klik w trakcie: poprzednia tapeta od razu zostaje
    setReveal({ bg, ...pointer.current, key: Date.now() });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [bg]);
  const finishReveal = () => {
    if (!reveal) return;
    setShownBg(reveal.bg);
    setReveal(null);
  };

  if (!state) {
    return (
      <div className="window">
        <div className="boot">Wczytywanie launchera…</div>
      </div>
    );
  }

  const patchSettings = async (patch: Partial<Settings>) => {
    try {
      setState(await api.updateSettings(patch));
    } catch (e) {
      flash('error', errText(e));
    }
  };

  return (
    <div className={`window theme-${shownBg ?? state.settings.background}`}>
      <div className="ambient" aria-hidden="true">
        <i className="blob b1" />
        <i className="blob b2" />
        <i className="blob b3" />
      </div>
      {reveal && (
        <div
          key={reveal.key}
          className={`theme-reveal theme-${reveal.bg}`}
          style={{ '--rx': `${reveal.x}px`, '--ry': `${reveal.y}px` } as CSSProperties}
          onAnimationEnd={(e) => e.target === e.currentTarget && finishReveal()}
          aria-hidden="true"
        >
          <div className="ambient">
            <i className="blob b1" />
            <i className="blob b2" />
            <i className="blob b3" />
          </div>
        </div>
      )}
      <TopBar
        maximized={maximized}
        onControl={(a) => api.windowControl(a)}
        settings={state.settings}
        onPatch={patchSettings}
        flash={flash}
      >
        <BottomTabs page={page} setPage={setPage} disabledMods={disabledMods} />
      </TopBar>

      <main className="content">
        {state.profiles.length === 0 && page !== 'settings' && <EmptyProfiles apply={setState} flash={flash} />}
        {state.profiles.length > 0 && page === 'home' && (
          <HomePage
            state={state}
            apply={setState}
            progress={progress}
            busy={busy}
            setBusy={setBusy}
            setPage={setPage}
            onLogin={login}
            flash={flash}
          />
        )}
        {state.profiles.length > 0 && page === 'mods' && <ModsPage state={state} flash={flash} />}
        {page === 'settings' && <SettingsPage state={state} apply={setState} flash={flash} onLogin={login} />}
      </main>


      {toast && <div className={`toast ${toast.kind}`}>{toast.text}</div>}


      <ConfirmHost />

      {device && (
        <div className="modal-backdrop">
          <div className="modal" role="dialog" aria-label="Logowanie Microsoft">
            <h3>Zaloguj się kontem Microsoft</h3>
            <p>W przeglądarce otworzyła się strona logowania Microsoft. Zaloguj się tam kontem z Minecraftem — launcher sam wykryje koniec logowania.</p>
            <div className="login-wait">
              <span className="login-spin" />
              Czekam na logowanie w przeglądarce…
            </div>
            <div className="modal-actions">
              <button className="btn primary" onClick={() => api.openExternal(device.uri)}>
                Otwórz stronę ponownie
              </button>
              <button className="btn ghost" onClick={() => api.cancelLogin()}>
                Anuluj
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
