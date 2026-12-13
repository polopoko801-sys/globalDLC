import { useState } from 'react';
import type { AppState } from '../../shared/types';
import { api, errText } from '../api';
import type { Flash } from '../App';
import { Icon } from '../icons';

/**
 * Brak profili: jeden duży, pulsujący przycisk „Nowy profil” na środku (z rozchodzącymi się falami),
 * zamiast pustych kart. Po kliknięciu powstaje profil Fabric na najnowszą wspieraną wersję.
 */
export function EmptyProfiles({ apply, flash, compact = false }: { apply: (s: AppState) => void; flash: Flash; compact?: boolean }) {
  const [busy, setBusy] = useState(false);
  const create = async () => {
    setBusy(true);
    try {
      apply(await api.createProfile(null));
      flash('ok', 'Utworzono nowy profil');
    } catch (e) {
      flash('error', errText(e));
    } finally {
      setBusy(false);
    }
  };
  return (
    <div className={`empty-profiles ${compact ? 'compact' : ''}`}>
      <div className="ep-stage">
        <i className="ep-wave" />
        <i className="ep-wave w2" />
        <i className="ep-wave w3" />
        <button className="ep-btn" onClick={create} disabled={busy}>
          <span className="ep-plus">
            <Icon name="plus" size={compact ? 22 : 28} />
          </span>
          <span className="ep-label">Nowy profil</span>
        </button>
      </div>
      {!compact && <p className="ep-hint">Nie masz żadnego profilu gry. Utwórz pierwszy, żeby grać.</p>}
    </div>
  );
}
