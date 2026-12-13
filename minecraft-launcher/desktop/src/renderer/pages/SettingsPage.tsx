import { useEffect, useState, type CSSProperties, type ReactNode } from 'react';
import type { AppState, Background, JavaInfo, Profile, ProfileStatus, Settings, VersionLists } from '../../shared/types';
import { api, errText, fmtRam } from '../api';
import type { Flash } from '../App';
import { Icon } from '../icons';
import { EmptyProfiles } from '../components/EmptyProfiles';
import { Dropdown } from '../components/Dropdown';

/** Wersja Minecrafta, pod którą jest zbudowany klient GlobalDLC. */
const CLIENT_MC = '1.21.11';
import { confirmDialog } from '../components/ConfirmDialog';

interface Props {
  state: AppState;
  apply: (s: AppState) => void;
  flash: Flash;
  onLogin: () => void;
}

export function SettingsPage({ state, apply, flash, onLogin }: Props) {
  const run = async (fn: () => Promise<AppState>) => {
    try {
      apply(await fn());
    } catch (e) {
      flash('error', errText(e));
    }
  };
  const patch = (p: Partial<Settings>) => run(() => api.updateSettings(p));

  return (
    <section className="page settings">
      <div className="page-head">
        <div>
          <h2>Ustawienia</h2>
          <p>Profile, pamięć, Java, folder gry, wygląd i logi launchera.</p>
        </div>
      </div>

      <div className="settings-grid">
        <Section title="Konto Microsoft" icon="user" tone="blue">
          {state.account ? (
            <>
              <p>
                Zalogowano jako <strong>{state.account.name}</strong>
              </p>
              <p className="muted mono small">{state.account.uuid}</p>
              <button className="btn" onClick={() => run(() => api.logout())}>
                <Icon name="logout" size={15} /> Wyloguj
              </button>
            </>
          ) : (
            <>
              {state.loginReady ? (
                <>
                  <p className="muted">Logujesz się na stronie Microsoftu w przeglądarce. Hasło nigdy nie trafia do launchera.</p>
                  <button className="btn primary" onClick={onLogin}>
                    Zaloguj kontem Microsoft
                  </button>
                </>
              ) : (
                <p className="muted">Logowanie kontem Microsoft będzie dostępne wkrótce. Na razie grasz offline.</p>
              )}
            </>
          )}
          {state.loginReady && <Check
            label="Tryb testowy: graj bez logowania (offline)"
            checked={state.settings.offlineMode}
            onChange={(v) => patch({ offlineMode: v })}
          />}
        </Section>

        {state.profiles.length > 0 ? (
          <ProfilesSection state={state} apply={apply} flash={flash} />
        ) : (
          <div className="card section wide">
            <EmptyProfiles apply={apply} flash={flash} compact />
          </div>
        )}

        <JavaSection state={state} flash={flash} patch={patch} />

        <Section title="Folder gry" icon="folder" tone="blue">
          <Field label="Katalog Minecrafta (biblioteki, zasoby, instancje)">
            <div className="row-inline">
              <input className="mono" readOnly value={state.settings.gameRoot} />
              <button
                className="btn"
                onClick={async () => {
                  const dir = await api.chooseFolder();
                  if (dir) await patch({ gameRoot: dir });
                }}
              >
                Zmień
              </button>
            </div>
          </Field>
          <p className="muted small">Zmiana katalogu nie przenosi istniejących plików — pobiorą się ponownie przy pierwszym uruchomieniu.</p>
          <button className="btn" onClick={() => api.openPath(state.settings.gameRoot).catch((e) => flash('error', errText(e)))}>
            <Icon name="folder" size={15} /> Otwórz katalog
          </button>
        </Section>

        <Section title="Rozdzielczość i uruchamianie" icon="gamepad" tone="green">
          <div className="two-col">
            <Field label="Szerokość">
              <NumberCommit value={state.settings.resolutionWidth} min={640} max={7680} onCommit={(v) => patch({ resolutionWidth: v })} />
            </Field>
            <Field label="Wysokość">
              <NumberCommit value={state.settings.resolutionHeight} min={480} max={4320} onCommit={(v) => patch({ resolutionHeight: v })} />
            </Field>
          </div>
          <Check label="Pełny ekran" checked={state.settings.fullscreen} onChange={(v) => patch({ fullscreen: v })} />
          <Check
            label="Zminimalizuj launcher podczas gry"
            checked={state.settings.minimizeOnLaunch}
            onChange={(v) => patch({ minimizeOnLaunch: v })}
          />
        </Section>

        <Section title="Wygląd launchera" icon="palette" tone="purple">
          <div className="bg-picks">
            {(
              [
                ['nebula', 'Kosmos', 'linear-gradient(135deg,#0b0519,#7c3aed)'],
                ['galaxy', 'Galaktyka', 'linear-gradient(135deg,#05060f,#93c5fd)'],
                ['blackhole', 'Czarna dziura', 'linear-gradient(135deg,#050307,#f97316)'],
                ['orion', 'Mgławica', 'linear-gradient(135deg,#12061a,#ec4899)'],
                ['blobs', 'Plamy', 'linear-gradient(135deg,#7c3aed,#f472b6)'],
                ['mesh', 'Kolory', 'linear-gradient(135deg,#06b6d4,#f59e0b)'],
              ] as [Background, string, string][]
            ).map(([id, label, grad]) => (
              <button
                key={id}
                className={`bg-pick ${state.settings.background === id ? 'on' : ''}`}
                onClick={() => patch({ background: id })}
              >
                <span style={{ background: grad }} />
                {label}
              </button>
            ))}
          </div>
        </Section>

        <LogsSection flash={flash} />
      </div>
    </section>
  );
}

function Section({ title, icon, tone, children }: { title: string; icon: 'user' | 'folder' | 'gamepad' | 'palette' | 'gear' | 'cube' | 'book' | 'file' | 'chip' | 'puzzle'; tone: string; children: ReactNode }) {
  return (
    <div className="card section">
      <header>
        <span className={`ico ${tone}`}>
          <Icon name={icon} size={16} />
        </span>
        <h3>{title}</h3>
      </header>
      <div className="section-body">{children}</div>
    </div>
  );
}

function Field({ label, children }: { label: string; children: ReactNode }) {
  return (
    <label className="field">
      <span>{label}</span>
      {children}
    </label>
  );
}

function Check({ label, checked, onChange }: { label: string; checked: boolean; onChange: (v: boolean) => void }) {
  return (
    <label className="check">
      <input type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)} />
      <span>{label}</span>
    </label>
  );
}

/** Pole tekstowe zapisywane przy utracie fokusu (unika zapisu po każdym znaku). */
function TextCommit({ value, onCommit, placeholder }: { value: string; onCommit: (v: string) => void; placeholder?: string }) {
  const [v, setV] = useState(value);
  useEffect(() => setV(value), [value]);
  return <input type="text" value={v} placeholder={placeholder} onChange={(e) => setV(e.target.value)} onBlur={() => v !== value && onCommit(v)} />;
}

function NumberCommit({ value, min, max, onCommit }: { value: number; min: number; max: number; onCommit: (v: number) => void }) {
  const [v, setV] = useState(String(value));
  useEffect(() => setV(String(value)), [value]);
  return (
    <input
      type="number"
      min={min}
      max={max}
      value={v}
      onChange={(e) => setV(e.target.value)}
      onBlur={() => {
        const n = Math.min(max, Math.max(min, Math.round(Number(v) || value)));
        setV(String(n));
        if (n !== value) onCommit(n);
      }}
    />
  );
}

// ---------------------------------------------------------------- profile

function ProfilesSection({ state, apply, flash }: { state: AppState; apply: (s: AppState) => void; flash: Flash }) {
  const [selId, setSelId] = useState(state.settings.selectedProfileId);
  const current = state.profiles.find((p) => p.id === selId) ?? state.profiles[0];
  const [draft, setDraft] = useState<Profile>(current);
  const [versions, setVersions] = useState<VersionLists | null>(null);
  const [snapshots, setSnapshots] = useState(false);

  useEffect(() => {
    api.listVersions().then(setVersions).catch((e) => flash('error', errText(e)));
  }, [flash]);

  useEffect(() => setDraft(current), [current.id, JSON.stringify(current)]); // eslint-disable-line react-hooks/exhaustive-deps

  const dirty = JSON.stringify(draft) !== JSON.stringify(current);
  const options = versions ? (snapshots ? [...versions.release, ...versions.snapshot] : versions.release) : [current.mcVersion];
  const fabricOk = !versions || versions.fabric.length === 0 || versions.fabric.includes(draft.mcVersion);

  const save = async () => {
    try {
      apply(await api.saveProfile(draft));
      flash('ok', 'Zapisano profil');
    } catch (e) {
      flash('error', errText(e));
    }
  };
  const add = async () => {
    try {
      const s = await api.createProfile(current.id);
      apply(s);
      setSelId(s.profiles[s.profiles.length - 1].id);
    } catch (e) {
      flash('error', errText(e));
    }
  };
  const remove = async (target: Profile = current) => {
    const ok = await confirmDialog({
      title: `Usunąć profil „${target.name}”?`,
      message: 'Pliki instancji zostaną na dysku.',
    });
    if (!ok) return;
    try {
      const s = await api.deleteProfile(target.id);
      apply(s);
      setSelId(s.settings.selectedProfileId);
    } catch (e) {
      flash('error', errText(e));
    }
  };

  return (
    <div className="card section wide">
      <header>
        <span className="ico orange">
          <Icon name="cube" size={16} />
        </span>
        <h3>Profile gry</h3>
        <div className="head-end">
          <button className="btn" onClick={add}>
            <Icon name="plus" size={14} /> Nowy profil
          </button>
        </div>
      </header>
      <div className="profiles">
        <ul className="profile-list">
          {state.profiles.map((p) => (
            <li key={p.id}>
              <button className={`row ${p.id === current.id ? 'on' : ''}`} onClick={() => setSelId(p.id)}>
                <div>
                  <strong>{p.name}</strong>
                  <small>
                    {p.mcVersion} · {p.loader === 'fabric' ? 'Fabric' : 'Vanilla'} · {fmtRam(p.ram)}
                  </small>
                </div>
              </button>
              <button className="row-del" title="Usuń profil" onClick={() => remove(p)}>
                <Icon name="trash" size={14} />
              </button>
            </li>
          ))}
        </ul>

        <div className="profile-form">
          <div className="two-col">
            <Field label="Nazwa profilu">
              <input value={draft.name} onChange={(e) => setDraft({ ...draft, name: e.target.value })} />
            </Field>
            <Field label="Notatka (na karcie wersji)">
              <input value={draft.note} onChange={(e) => setDraft({ ...draft, note: e.target.value })} />
            </Field>
          </div>
          <div className="two-col">
            <Field label="Wersja Minecrafta">
              <Dropdown
                value={draft.mcVersion}
                onChange={(v) => setDraft({ ...draft, mcVersion: v })}
                options={options.map((v) => ({ value: v, label: v, badge: v === CLIENT_MC ? 'GlobalDLC' : undefined }))}
              />
            </Field>
            <Field label="Loader">
              <Dropdown<Profile['loader']>
                value={draft.loader}
                onChange={(v) => setDraft({ ...draft, loader: v })}
                options={[
                  { value: 'fabric', label: 'Fabric', hint: 'obsługuje mody i klienta' },
                  { value: 'vanilla', label: 'Vanilla', hint: 'czysta gra' },
                ]}
              />
            </Field>
          </div>
          <Check label="Pokaż snapshoty" checked={snapshots} onChange={setSnapshots} />
          {!fabricOk && <p className="warn small">Fabric nie publikuje loadera dla {draft.mcVersion} — wybierz inną wersję lub Vanilla.</p>}

          <Field label={`Pamięć RAM: ${fmtRam(draft.ram)}`}>
            <input
              type="range"
              min={1024}
              max={16384}
              step={512}
              value={draft.ram}
              style={{ '--fill': `${((draft.ram - 1024) / (16384 - 1024)) * 100}%` } as CSSProperties}
              onChange={(e) => setDraft({ ...draft, ram: Number(e.target.value) })}
            />
          </Field>

          <Field label="Ścieżka Javy (puste = ustawienie globalne)">
            <div className="row-inline">
              <input className="mono" value={draft.javaPath} onChange={(e) => setDraft({ ...draft, javaPath: e.target.value })} />
              <button
                className="btn"
                onClick={async () => {
                  const p = await api.chooseJava();
                  if (p) setDraft({ ...draft, javaPath: p });
                }}
              >
                Wybierz…
              </button>
            </div>
          </Field>
          <Field label="Dodatkowe argumenty JVM">
            <input className="mono" value={draft.jvmArgs} placeholder="-XX:+UseG1GC" onChange={(e) => setDraft({ ...draft, jvmArgs: e.target.value })} />
          </Field>

          <div className="form-actions">
            <button className="btn primary" disabled={!dirty} onClick={save}>
              Zapisz profil
            </button>
            <button className="btn ghost" disabled={!dirty} onClick={() => setDraft(current)}>
              Cofnij zmiany
            </button>
            <button className="btn danger" onClick={() => remove()}>
              <Icon name="trash" size={14} /> Usuń profil
            </button>
          </div>
          <ProfileChecks profile={current} />
        </div>
      </div>
    </div>
  );
}

function ProfileChecks({ profile }: { profile: Profile }) {
  const [status, setStatus] = useState<ProfileStatus | null>(null);
  useEffect(() => {
    api.profileStatus(profile.id).then(setStatus).catch(() => setStatus(null));
  }, [profile]);
  if (!status) return <p className="muted small">Sprawdzam profil…</p>;
  const ok = status.checks.filter((c) => c.ok).length;
  const all = status.checks.length;
  const done = ok === all;
  return (
    <div className={`pstat ${done ? 'done' : ''}`}>
      <div className="pstat-head">
        <strong>Stan profilu</strong>
        <span className="pstat-pill">{done ? 'Gotowy do gry' : `${ok}/${all} gotowe`}</span>
      </div>
      <div className="pstat-bar">
        <i style={{ width: `${all ? (ok / all) * 100 : 0}%` }} />
      </div>
      <ul className="pstat-list">
        {status.checks.map((c) => (
          <li key={c.label} className={c.ok ? 'ok' : 'bad'}>
            <span className="pstat-ico">
              <Icon name={c.ok ? 'check' : 'close'} size={11} />
            </span>
            {c.label}
          </li>
        ))}
      </ul>
      <button className="pstat-dir" title={status.instanceDir} onClick={() => api.openPath(status.instanceDir).catch(() => {})}>
        <Icon name="folder" size={14} />
        <span className="mono">{status.instanceDir}</span>
        <small>Otwórz</small>
      </button>
    </div>
  );
}

// ---------------------------------------------------------------- Java

function JavaSection({ state, flash, patch }: { state: AppState; flash: Flash; patch: (p: Partial<Settings>) => void }) {
  const [found, setFound] = useState<JavaInfo[] | null>(null);
  const [busy, setBusy] = useState(false);
  const detect = async () => {
    setBusy(true);
    try {
      setFound(await api.detectJava());
    } catch (e) {
      flash('error', errText(e));
    } finally {
      setBusy(false);
    }
  };
  return (
    <Section title="Java" icon="gear" tone="gray">
      <Field label="Domyślne java.exe (puste = autodetekcja)">
        <TextCommit value={state.settings.javaPath} onCommit={(v) => patch({ javaPath: v.trim() })} />
      </Field>
      <div className="row-inline">
        <button className="btn" onClick={detect} disabled={busy}>
          <Icon name="refresh" size={14} /> {busy ? 'Szukam…' : 'Wykryj Javy'}
        </button>
        <button
          className="btn ghost"
          onClick={async () => {
            const p = await api.chooseJava();
            if (p) patch({ javaPath: p });
          }}
        >
          Wybierz java.exe…
        </button>
      </div>
      {found && (
        <ul className="java-list">
          {found.length === 0 && <li className="bad">Nie znaleziono Javy. Zainstaluj Eclipse Temurin (adoptium.net).</li>}
          {found.map((j) => (
            <li key={j.path}>
              <div>
                <strong>Java {j.major}</strong>
                <small className="mono">{j.path}</small>
              </div>
              <button className="btn small-btn" onClick={() => patch({ javaPath: j.path })}>
                Użyj
              </button>
            </li>
          ))}
        </ul>
      )}
      <p className="muted small">Minecraft 1.21 wymaga Javy 21, starsze wersje — Javy 8/16/17. Launcher sprawdza wymaganą wersję przed startem.</p>
    </Section>
  );
}

// ---------------------------------------------------------------- logi

function LogsSection({ flash }: { flash: Flash }) {
  const [lines, setLines] = useState<string[]>([]);
  const reload = () =>
    api
      .getLogs()
      .then(setLines)
      .catch((e) => flash('error', errText(e)));
  useEffect(() => {
    reload();
    return api.onLog((line) => setLines((prev) => [...prev.slice(-299), line]));
  }, []); // eslint-disable-line react-hooks/exhaustive-deps
  return (
    <Section title="Logi" icon="file" tone="gray">
      <pre className="log-box">{lines.length ? lines.join('\n') : 'Brak wpisów.'}</pre>
      <div className="row-inline">
        <button className="btn" onClick={reload}>
          <Icon name="refresh" size={14} /> Odśwież
        </button>
        <button
          className="btn"
          onClick={async () => api.openPath(await api.logFile()).catch((e) => flash('error', errText(e)))}
        >
          Otwórz plik logu
        </button>
      </div>
    </Section>
  );
}
