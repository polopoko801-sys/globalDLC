import { useCallback, useEffect, useState } from 'react';
import type { AppState, ModInfo } from '../../shared/types';
import { api, errText, loaderLabel } from '../api';
import type { Flash } from '../App';
import { Icon } from '../icons';
import { confirmDialog } from '../components/ConfirmDialog';

/** Ostatnia lista modów per profil — ponowne wejście w zakładkę pokazuje ją od razu. */
const modsCache = new Map<string, ModInfo[]>();

const HUES = ['#60a5fa', '#a78bfa', '#34d399', '#f472b6', '#fbbf24', '#f87171', '#22d3ee'];
const hueOf = (s: string) => HUES[[...s].reduce((a, c) => a + c.charCodeAt(0), 0) % HUES.length];

/** Ikona moda z jara; bez ikony — pierwsza litera na kolorowym tle. */
function ModIcon({ mod, big = false }: { mod: ModInfo; big?: boolean }) {
  const [broken, setBroken] = useState(false);
  const cls = `mod-ico${big ? ' big' : ''}`;
  if (mod.icon && !broken) {
    return (
      <span className={`${cls} has-img`}>
        <img src={mod.icon} alt="" onError={() => setBroken(true)} />
      </span>
    );
  }
  return (
    <span className={cls} style={{ background: `linear-gradient(145deg, ${hueOf(mod.id)}, #1e2a52)` }}>
      {mod.name.charAt(0).toUpperCase()}
    </span>
  );
}

export function ModsPage({ state, flash }: { state: AppState; flash: Flash }) {
  const profile = state.profiles.find((p) => p.id === state.settings.selectedProfileId) ?? state.profiles[0];
  const fabric = profile.loader === 'fabric';
  const [mods, setModsState] = useState<ModInfo[]>(() => modsCache.get(profile.id) ?? []);
  const [loaded, setLoaded] = useState(() => modsCache.has(profile.id));
  const setMods = useCallback(
    (list: ModInfo[]) => {
      modsCache.set(profile.id, list);
      setModsState(list);
      setLoaded(true);
    },
    [profile.id],
  );
  const [query, setQuery] = useState('');
  const [selected, setSelected] = useState<string | null>(null);

  const load = useCallback(() => {
    api
      .listMods(profile.id)
      .then(setMods)
      .catch((e) => {
        setLoaded(true);
        flash('error', errText(e));
      });
  }, [profile.id, flash, setMods]);

  useEffect(() => {
    setSelected(null);
    const cached = modsCache.get(profile.id);
    setModsState(cached ?? []);
    setLoaded(!!cached);
    load();
  }, [load]);

  const q = query.trim().toLowerCase();
  const shown = mods.filter((m) => !q || `${m.name} ${m.id} ${m.description}`.toLowerCase().includes(q));
  const current = mods.find((m) => m.file === selected) ?? null;

  const run = async (fn: () => Promise<ModInfo[]>, ok?: string) => {
    try {
      setMods(await fn());
      if (ok) flash('ok', ok);
    } catch (e) {
      flash('error', errText(e));
    }
  };

  return (
    <section className="page">
      <div className="page-head">
        <div>
          <h2>Mody</h2>
          <p>
            {profile.note || profile.name} · {fabric ? `Fabric ${profile.mcVersion}` : 'Vanilla — mody wymagają profilu Fabric'}
          </p>
        </div>
        <div className="head-actions">
          <label className="search">
            <Icon name="search" size={16} />
            <input placeholder="Szukaj modów" value={query} onChange={(e) => setQuery(e.target.value)} />
          </label>
          <button
            className="btn primary"
            disabled={!fabric}
            onClick={() => run(() => api.addMods(profile.id), 'Dodano mody')}
          >
            <Icon name="plus" size={15} /> Dodaj mody
          </button>
          <button
            className="btn"
            onClick={() => api.openModsFolder(profile.id).catch((e) => flash('error', errText(e)))}
          >
            <Icon name="folder" size={15} /> Folder modów
          </button>
          <button className="btn ghost" onClick={load} title="Odśwież">
            <Icon name="refresh" size={15} />
          </button>
        </div>
      </div>

      <div className="mods-layout">
        <div className="mods-list">
          {!loaded && (
            <div className="empty card">
              <Icon name="refresh" size={32} />
              <strong>Wczytywanie modów…</strong>
            </div>
          )}
          {loaded && mods.length === 0 && (
            <div className="empty card">
              <Icon name="puzzle" size={32} />
              <strong>Brak modów w tym profilu</strong>
              <span>Dodaj pliki .jar przyciskiem „Dodaj mody”. Mody trafiają do katalogu mods profilu.</span>
            </div>
          )}
          {shown.map((m) => (
            <div
              key={m.file}
              className={`card mod-card ${selected === m.file ? 'sel' : ''} ${m.enabled ? '' : 'off'}`}
              onClick={() => setSelected(m.file)}
            >
              <ModIcon mod={m} />
              <div className="mod-main">
                <strong>{m.name}</strong>
                <small>
                  {m.id}
                  {m.version ? ` · v${m.version}` : ''}
                </small>
                <p>{m.description || 'Brak opisu.'}</p>
              </div>
              <button
                className={`switch ${m.enabled ? 'on' : ''}`}
                role="switch"
                aria-checked={m.enabled}
                title={m.enabled ? 'Wyłącz mod' : 'Włącz mod'}
                onClick={(e) => {
                  e.stopPropagation();
                  run(() => api.setModEnabled(profile.id, m.file, !m.enabled));
                }}
              >
                <span />
              </button>
              <button
                className="icon-btn danger"
                title="Usuń mod"
                onClick={async (e) => {
                  e.stopPropagation();
                  const ok = await confirmDialog({
                    title: 'Usunąć mod?',
                    message: (
                      <>
                        Plik <b>{m.file}</b> zostanie usunięty z folderu mods tego profilu.
                      </>
                    ),
                  });
                  if (ok) run(() => api.removeMod(profile.id, m.file), 'Usunięto mod');
                }}
              >
                <Icon name="trash" size={15} />
              </button>
            </div>
          ))}
        </div>

        <aside className="card mod-detail">
          {current ? (
            <>
              <ModIcon mod={current} big />
              <h3>{current.name}</h3>
              <dl>
                <dt>Identyfikator</dt>
                <dd>{current.id}</dd>
                <dt>Wersja</dt>
                <dd>{current.version || 'nieznana'}</dd>
                <dt>Autorzy</dt>
                <dd>{current.authors.join(', ') || 'nieznani'}</dd>
                <dt>Plik</dt>
                <dd className="mono">{current.file}</dd>
                <dt>Rozmiar</dt>
                <dd>{current.sizeKb} KB</dd>
                <dt>Status</dt>
                <dd>{current.enabled ? 'Włączony' : 'Wyłączony'}</dd>
              </dl>
              <p className="muted">{current.description}</p>
              <p className="muted small">Profil: {profile.name} · {loaderLabel(profile.loader)} {profile.mcVersion}</p>
            </>
          ) : (
            <div className="detail-empty">
              <Icon name="file" size={28} />
              <p>Wybierz mod, aby zobaczyć szczegóły.</p>
            </div>
          )}
        </aside>
      </div>
    </section>
  );
}
