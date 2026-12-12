import { useCallback, useEffect, useState } from 'react';
import type { AppState, DeviceCode, ProgressEvent, Settings } from '../shared/types';
import { api, errText } from './api';
import { TopBar } from './components/TopBar';
import { BottomTabs } from './components/BottomTabs';
import { ConfirmHost } from './components/ConfirmDialog';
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
    <div className={`window theme-${state.settings.background}`}>
      <div className="ambient" aria-hidden="true">
        <i className="blob b1" />
        <i className="blob b2" />
        <i className="blob b3" />
      </div>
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
        {page === 'home' && (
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
        {page === 'mods' && <ModsPage state={state} flash={flash} />}
        {page === 'settings' && <SettingsPage state={state} apply={setState} flash={flash} onLogin={login} />}
      </main>


      {toast && <div className={`toast ${toast.kind}`}>{toast.text}</div>}

      <ConfirmHost />

      {device && (
        <div className="modal-backdrop">
          <div className="modal" role="dialog" aria-label="Logowanie Microsoft">
            <h3>Zaloguj się kontem Microsoft</h3>
            <p>Otwórz stronę logowania i wpisz poniższy kod. Launcher sam wykryje zakończenie logowania.</p>
            <div className="device-code">{device.userCode}</div>
            <div className="modal-actions">
              <button className="btn" onClick={() => navigator.clipboard.writeText(device.userCode)}>
                Kopiuj kod
              </button>
              <button className="btn primary" onClick={() => api.openExternal(device.uri)}>
                Otwórz stronę logowania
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
