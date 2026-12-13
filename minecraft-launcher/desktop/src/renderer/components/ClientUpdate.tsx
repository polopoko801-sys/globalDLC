import { useCallback, useEffect, useState } from 'react';
import type { ClientUpdateInfo } from '../../shared/types';
import { api, errText } from '../api';
import type { Flash } from '../App';
import { Icon } from '../icons';

const CHECK_EVERY_MS = 60 * 1000;

function fmtSize(bytes?: number): string {
  if (!bytes) return '';
  return `${(bytes / (1024 * 1024)).toFixed(bytes > 100 * 1024 * 1024 ? 0 : 1)} MB`;
}

/**
 * Karta „nowa wersja klienta GlobalDLC”: pojawia się tylko, gdy manifest ma innego klienta niż zainstalowany.
 * „Pobierz” ściąga jara z paskiem postępu i launcher sam go podmienia (oraz wgrywa do modów profilu).
 */
export function ClientUpdate({ flash, onInstalled }: { flash: Flash; onInstalled: () => void }) {
  const [info, setInfo] = useState<ClientUpdateInfo | null>(null);
  const [busy, setBusy] = useState(false);
  const [fraction, setFraction] = useState<number | null>(null);
  const [hidden, setHidden] = useState(false);

  const check = useCallback(() => {
    api
      .checkClientUpdate()
      .then((r) => {
        setInfo(r);
        if (r.status === 'available') setHidden(false);
      })
      .catch(() => {
        // brak sieci / manifestu: karta po prostu się nie pokazuje
      });
  }, []);

  useEffect(() => {
    check();
    const t = window.setInterval(check, CHECK_EVERY_MS);
    const off = api.onClientProgress(setFraction);
    window.addEventListener('focus', check);
    return () => {
      window.removeEventListener('focus', check);
      window.clearInterval(t);
      off();
    };
  }, [check]);

  const download = async () => {
    setBusy(true);
    setFraction(0);
    try {
      const r = await api.downloadClientUpdate();
      setInfo(r);
      flash('ok', r.message);
      onInstalled();
    } catch (e) {
      flash('error', errText(e));
    } finally {
      setBusy(false);
      setFraction(null);
    }
  };

  if (!info || info.status !== 'available' || (hidden && !busy)) return null;

  const pct = fraction == null ? null : Math.round(fraction * 100);
  return (
    <div className="client-update card" role="status">
      <span className="cu-ico">
        <Icon name="rocket" size={18} />
      </span>
      <div className="cu-text">
        <strong>Nowa wersja klienta GlobalDLC</strong>
        <small>
          {info.installed ? `${info.installed} → ` : ''}
          {info.latest}
          {info.size ? ` · ${fmtSize(info.size)}` : ''}
          {info.notes ? ` · ${info.notes}` : ''}
        </small>
        {busy && (
          <span className="cu-bar">
            <i className={pct == null ? 'indet' : ''} style={pct == null ? undefined : { width: `${pct}%` }} />
          </span>
        )}
      </div>
      <button className="btn primary" onClick={download} disabled={busy}>
        {busy ? (pct == null ? 'Pobieram…' : `Pobieram ${pct}%`) : 'Pobierz'}
      </button>
      {!busy && (
        <button className="icon-btn" title="Później" onClick={() => setHidden(true)}>
          <Icon name="close" size={13} />
        </button>
      )}
    </div>
  );
}
