import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Icon } from '../icons';

export interface ConfirmOptions {
  title: string;
  message?: ReactNode;
  confirmText?: string;
  cancelText?: string;
  danger?: boolean;
}

type Request = ConfirmOptions & { resolve: (ok: boolean) => void };

let show: ((r: Request) => void) | null = null;

/** Launcherowy zamiennik window.confirm — zwraca true po potwierdzeniu. */
export function confirmDialog(opts: ConfirmOptions): Promise<boolean> {
  return new Promise((resolve) => {
    if (!show) {
      resolve(window.confirm(opts.title));
      return;
    }
    show({ ...opts, resolve });
  });
}

/** Montowany raz w App: rysuje okno potwierdzenia, gdy ktoś wywoła confirmDialog. */
export function ConfirmHost() {
  const [req, setReq] = useState<Request | null>(null);
  const [closing, setClosing] = useState(false);
  const okRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    show = (r) => {
      setClosing(false);
      setReq(r);
    };
    return () => {
      show = null;
    };
  }, []);

  const close = (ok: boolean) => {
    if (!req || closing) return;
    setClosing(true);
    const r = req;
    window.setTimeout(() => {
      setReq(null);
      setClosing(false);
      r.resolve(ok);
    }, 140);
  };

  useEffect(() => {
    if (!req) return;
    okRef.current?.focus();
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') close(false);
      else if (e.key === 'Enter') close(true);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  });

  if (!req) return null;
  const danger = req.danger ?? true;

  return (
    <div className={`modal-backdrop confirm-backdrop ${closing ? 'out' : ''}`} onMouseDown={() => close(false)}>
      <div
        className={`modal confirm ${danger ? 'danger' : ''}`}
        role="alertdialog"
        aria-modal="true"
        aria-label={req.title}
        onMouseDown={(e) => e.stopPropagation()}
      >
        <span className="confirm-ico">
          <Icon name="trash" size={22} />
        </span>
        <h3>{req.title}</h3>
        {req.message && <p>{req.message}</p>}
        <div className="confirm-actions">
          <button className="btn ghost" onClick={() => close(false)}>
            {req.cancelText ?? 'Anuluj'}
          </button>
          <button ref={okRef} className={`btn ${danger ? 'danger-solid' : 'primary'}`} onClick={() => close(true)}>
            {req.confirmText ?? 'Usuń'}
          </button>
        </div>
      </div>
    </div>
  );
}
