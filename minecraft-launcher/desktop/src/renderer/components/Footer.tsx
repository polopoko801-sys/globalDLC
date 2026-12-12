import type { Settings } from '../../shared/types';
import { AUTHOR } from '../../shared/types';
import { api } from '../api';
import { Icon } from '../icons';

export function Footer({ settings }: { settings: Settings }) {
  return (
    <footer className="footer">
      <button className="foot-link" onClick={() => api.openExternal(AUTHOR.url)}>
        Autor: {AUTHOR.name} <Icon name="external" size={12} />
      </button>
      <div className="foot-right">
        <button className="foot-link" onClick={() => api.openExternal(settings.supportUrl)}>
          <Icon name="heart" size={13} className="heart" />
          Wesprzyj
        </button>
        <span className="dot-sep" />
        <button className="foot-link" onClick={() => api.openExternal(settings.docsUrl)}>
          Dokumentacja
        </button>
      </div>
    </footer>
  );
}
