// Logowanie kontem Microsoft: przeglądarka (OAuth 2.0 + PKCE, powrót na http://localhost) → Xbox Live → XSTS
// → Minecraft Services. Gracz tylko loguje się na stronie Microsoftu - nic nie wpisuje w launcherze.
// ID aplikacji (Azure) jest wbudowane niżej: MS_CLIENT_ID. Instrukcja: desktop/README.md.

import { createHash, randomBytes } from 'node:crypto';
import { createServer } from 'node:http';
import type { AddressInfo } from 'node:net';
import { BrowserWindow } from 'electron';

import { AccountInfo } from '../shared/types';
import { requestJson } from './net';
import { log } from './logger';
import { clearSession, getAccount, getSecrets, getSettings, setSession } from './store';

/**
 * ID aplikacji launchera w Azure (Rejestracje aplikacji → „konta osobiste Microsoft”, platforma „Aplikacje
 * mobilne i klasyczne” z adresem przekierowania http://localhost, publiczny klient). Wpisuje go twórca launchera
 * raz - gracze nigdy go nie widzą. Ustawienie msClientId w configu, jeśli jest, ma pierwszeństwo.
 */
export const MS_CLIENT_ID = '';

// Bez własnego ID: logowanie login.live.com z publicznym ID launchera Minecrafta (tak jak menedżer kont w
// kliencie, MicrosoftAuth.java) - strona „Zaloguj się, aby kontynuować Minecraft”, otwierana w okienku launchera.
const LIVE_CLIENT_ID = '00000000402b5328';
const LIVE_AUTHORIZE = 'https://login.live.com/oauth20_authorize.srf';
const LIVE_TOKEN = 'https://login.live.com/oauth20_token.srf';
const LIVE_REDIRECT = 'https://login.live.com/oauth20_desktop.srf';
const LIVE_SCOPE = 'service::user.auth.xboxlive.com::MBI_SSL';

const AUTHORIZE_URL = 'https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize';
const DEVICE_URL = 'https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode';
const TOKEN_URL = 'https://login.microsoftonline.com/consumers/oauth2/v2.0/token';
const SCOPE = 'XboxLive.signin offline_access';
const JSON_HEADERS = { 'Content-Type': 'application/json', Accept: 'application/json' };
const FORM_HEADERS = { 'Content-Type': 'application/x-www-form-urlencoded', Accept: 'application/json' };

const XSTS_ERRORS: Record<string, string> = {
  '2148916233': 'To konto Microsoft nie ma profilu Xbox. Załóż go na xbox.com i spróbuj ponownie.',
  '2148916235': 'Xbox Live nie jest dostępny w Twoim kraju.',
  '2148916238': 'Konto dziecka — dorosły musi dodać je do rodziny Microsoft.',
};

/** Czy logowanie Microsoft jest w ogóle możliwe (jest ID aplikacji). */
export function loginReady(): boolean {
  return true;
}

function ownClientId(): string {
  return getSettings().msClientId.trim() || MS_CLIENT_ID;
}

function clientId(): string {
  const id = getSettings().msClientId.trim() || MS_CLIENT_ID;
  if (!id) {
    // brak ID aplikacji (MS_CLIENT_ID wyżej): Microsoft odrzuciłby logowanie, więc nie otwieramy strony na próżno
    throw new Error('Logowanie Microsoft nie jest jeszcze włączone w tym launcherze. Na razie graj w trybie offline (Ustawienia → Konto).');
  }
  return id;
}

function postForm(url: string, form: Record<string, string>) {
  return requestJson(url, { method: 'POST', headers: FORM_HEADERS, body: new URLSearchParams(form) });
}

function sleep(ms: number, signal: AbortSignal): Promise<void> {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(resolve, ms);
    signal.addEventListener(
      'abort',
      () => {
        clearTimeout(timer);
        reject(new Error('Anulowano logowanie.'));
      },
      { once: true },
    );
  });
}

async function xboxChain(msAccess: string, msRefresh: string | undefined, live = false): Promise<void> {
  const xbl = await requestJson('https://user.auth.xboxlive.com/user/authenticate', {
    method: 'POST',
    headers: JSON_HEADERS,
    body: JSON.stringify({
      Properties: { AuthMethod: 'RPS', SiteName: 'user.auth.xboxlive.com', RpsTicket: live ? msAccess : `d=${msAccess}` },
      RelyingParty: 'http://auth.xboxlive.com',
      TokenType: 'JWT',
    }),
  });
  if (!xbl.ok) throw new Error(`Nie udało się zalogować do Xbox Live (${xbl.status}).`);

  const xsts = await requestJson('https://xsts.auth.xboxlive.com/xsts/authorize', {
    method: 'POST',
    headers: JSON_HEADERS,
    body: JSON.stringify({
      Properties: { SandboxId: 'RETAIL', UserTokens: [xbl.json.Token] },
      RelyingParty: 'rp://api.minecraftservices.com/',
      TokenType: 'JWT',
    }),
  });
  if (!xsts.ok) {
    throw new Error(XSTS_ERRORS[String(xsts.json.XErr)] ?? `Xbox XSTS odrzucił logowanie (XErr ${xsts.json.XErr ?? xsts.status}).`);
  }
  const uhs: string | undefined = xsts.json.DisplayClaims?.xui?.[0]?.uhs;
  if (!uhs) throw new Error('Xbox nie zwrócił identyfikatora użytkownika.');

  const mc = await requestJson('https://api.minecraftservices.com/authentication/login_with_xbox', {
    method: 'POST',
    headers: JSON_HEADERS,
    body: JSON.stringify({ identityToken: `XBL3.0 x=${uhs};${xsts.json.Token}` }),
  });
  if (!mc.ok) throw new Error(`Logowanie do Minecraft Services nie powiodło się (${mc.status}).`);

  const token: string = mc.json.access_token;
  const expiresIn = Number(mc.json.expires_in ?? 86400);
  const auth = { Authorization: `Bearer ${token}` };

  const ent = await requestJson('https://api.minecraftservices.com/entitlements/mcstore', { headers: auth });
  if (ent.ok && Array.isArray(ent.json.items) && ent.json.items.length === 0) {
    throw new Error('To konto nie ma Minecrafta Java Edition.');
  }

  const profile = await requestJson('https://api.minecraftservices.com/minecraft/profile', { headers: auth });
  if (!profile.ok || !profile.json.id) {
    throw new Error('Konto nie ma profilu Minecraft — ustaw nick w oficjalnym launcherze Minecraft.');
  }

  const account: AccountInfo = { name: profile.json.name, uuid: profile.json.id };
  setSession(account, {
    mcAccessToken: token,
    mcExpiresAt: Date.now() + expiresIn * 1000,
    msRefreshToken: msRefresh,
    msLive: live,
  });
  log('INFO', `Zalogowano jako ${account.name}`);
}

const DONE_PAGE = (ok: boolean, text: string) => `<!doctype html><html lang="pl"><head><meta charset="utf-8">
<title>GlobalDLC</title><style>body{margin:0;height:100vh;display:grid;place-items:center;background:#0b1020;color:#e8ecff;
font:16px system-ui,sans-serif}div{text-align:center}h1{font-size:22px;margin:0 0 8px;color:${ok ? '#7ee2a8' : '#ff8f8f'}}
p{margin:0;opacity:.7}</style></head><body><div><h1>${ok ? 'Zalogowano' : 'Logowanie nieudane'}</h1><p>${text}</p></div></body></html>`;

const b64url = (b: Buffer) => b.toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');

/**
 * Logowanie w okienku launchera stroną login.live.com. Okno ma własną, tymczasową sesję (nic nie zostaje po
 * zamknięciu), a kod przechwytujemy z przekierowania na oauth20_desktop.srf.
 */
export async function loginWithLiveWindow(parent: BrowserWindow | null, signal: AbortSignal): Promise<AccountInfo> {
  const url = new URL(LIVE_AUTHORIZE);
  url.search = new URLSearchParams({
    client_id: LIVE_CLIENT_ID,
    response_type: 'code',
    scope: LIVE_SCOPE,
    redirect_uri: LIVE_REDIRECT,
    prompt: 'select_account',
  }).toString();

  const win = new BrowserWindow({
    width: 520,
    height: 700,
    parent: parent ?? undefined,
    modal: !!parent,
    title: 'Zaloguj się — Microsoft',
    autoHideMenuBar: true,
    backgroundColor: '#1f1f1f',
    webPreferences: { partition: `msa-${Date.now()}`, contextIsolation: true, sandbox: true, nodeIntegration: false },
  });

  const code = await new Promise<string>((resolve, reject) => {
    let done = false;
    const end = (fn: () => void) => {
      if (done) return;
      done = true;
      fn();
      if (!win.isDestroyed()) win.close();
    };
    const check = (target: string) => {
      if (!target.startsWith(LIVE_REDIRECT)) return;
      const u = new URL(target);
      const c = u.searchParams.get('code');
      if (c) end(() => resolve(c));
      else end(() => reject(new Error(u.searchParams.get('error_description') ?? 'Logowanie zostało przerwane.')));
    };
    win.webContents.on('will-redirect', (_e, target) => check(target));
    win.webContents.on('will-navigate', (_e, target) => check(target));
    win.webContents.on('did-navigate', (_e, target) => check(target));
    win.on('closed', () => {
      if (!done) {
        done = true;
        reject(new Error('Anulowano logowanie.'));
      }
    });
    signal.addEventListener('abort', () => end(() => reject(new Error('Anulowano logowanie.'))), { once: true });
    void win.loadURL(url.toString()).catch(() => {});
  });

  const tok = await postForm(LIVE_TOKEN, {
    client_id: LIVE_CLIENT_ID,
    grant_type: 'authorization_code',
    code,
    redirect_uri: LIVE_REDIRECT,
    scope: LIVE_SCOPE,
  });
  if (!tok.ok || !tok.json.access_token) throw new Error(tok.json.error_description ?? `Microsoft odrzucił logowanie (${tok.status}).`);
  await xboxChain(tok.json.access_token, tok.json.refresh_token, true);
  const acc = getAccount();
  if (!acc) throw new Error('Nie udało się zapisać konta.');
  return acc;
}

/** Logowanie: własne ID aplikacji → przeglądarka z PKCE, bez niego → okienko login.live.com. */
export function loginMicrosoft(parent: BrowserWindow | null, open: (url: string) => void, signal: AbortSignal): Promise<AccountInfo> {
  return ownClientId() ? loginWithBrowser(open, signal) : loginWithLiveWindow(parent, signal);
}

/**
 * Logowanie w przeglądarce: launcher otwiera stronę Microsoftu, gracz się loguje, a Microsoft odsyła go na
 * chwilowy serwer launchera na http://localhost:PORT z kodem, który launcher wymienia na tokeny (z PKCE, więc kod
 * przechwycony przez kogoś innego jest bezużyteczny). `open` dostaje adres strony logowania.
 */
export async function loginWithBrowser(open: (url: string) => void, signal: AbortSignal): Promise<AccountInfo> {
  const id = clientId();
  const verifier = b64url(randomBytes(48));
  const challenge = b64url(createHash('sha256').update(verifier).digest());
  const state = b64url(randomBytes(16));

  let finish: (r: { code?: string; error?: string }) => void = () => {};
  const result = new Promise<{ code?: string; error?: string }>((resolve) => (finish = resolve));

  const server = createServer((req, res) => {
    const u = new URL(req.url ?? '/', 'http://localhost');
    if (u.pathname !== '/') {
      res.writeHead(404).end();
      return;
    }
    const code = u.searchParams.get('code');
    const err = u.searchParams.get('error_description') ?? u.searchParams.get('error');
    const okState = u.searchParams.get('state') === state;
    res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
    if (code && okState) {
      res.end(DONE_PAGE(true, 'Możesz zamknąć tę kartę i wrócić do launchera.'));
      finish({ code });
    } else {
      res.end(DONE_PAGE(false, 'Wróć do launchera i spróbuj ponownie.'));
      finish({ error: err ?? 'Nieprawidłowa odpowiedź logowania.' });
    }
  });
  await new Promise<void>((resolve, reject) => {
    server.once('error', reject);
    server.listen(0, '127.0.0.1', () => resolve());
  });
  const port = (server.address() as AddressInfo).port;
  const redirect = `http://localhost:${port}`;

  const onAbort = () => finish({ error: 'Anulowano logowanie.' });
  signal.addEventListener('abort', onAbort, { once: true });
  const timeout = setTimeout(() => finish({ error: 'Logowanie trwało za długo — spróbuj ponownie.' }), 10 * 60_000);

  try {
    const url = new URL(AUTHORIZE_URL);
    url.search = new URLSearchParams({
      client_id: id,
      response_type: 'code',
      redirect_uri: redirect,
      scope: SCOPE,
      state,
      code_challenge: challenge,
      code_challenge_method: 'S256',
      prompt: 'select_account',
    }).toString();
    open(url.toString());

    const r = await result;
    if (!r.code) throw new Error(r.error ?? 'Logowanie nieudane.');

    const tok = await postForm(TOKEN_URL, {
      grant_type: 'authorization_code',
      client_id: id,
      code: r.code,
      redirect_uri: redirect,
      code_verifier: verifier,
      scope: SCOPE,
    });
    if (!tok.ok) throw new Error(tok.json.error_description ?? `Microsoft odrzucił logowanie (${tok.status}).`);

    await xboxChain(tok.json.access_token, tok.json.refresh_token);
    const acc = getAccount();
    if (!acc) throw new Error('Nie udało się zapisać konta.');
    return acc;
  } finally {
    clearTimeout(timeout);
    signal.removeEventListener('abort', onAbort);
    server.close();
  }
}

/**
 * Pełne logowanie device-code. `onCode` dostaje kod do wpisania na microsoft.com/link.
 * Zwraca konto po zapisaniu sesji.
 */
export async function loginWithDeviceCode(
  onCode: (userCode: string, uri: string) => void,
  signal: AbortSignal,
): Promise<AccountInfo> {
  const id = clientId();
  const dc = await postForm(DEVICE_URL, { client_id: id, scope: SCOPE });
  if (!dc.ok) throw new Error(`Microsoft odrzucił żądanie kodu: ${dc.json.error_description ?? dc.status}`);

  onCode(dc.json.user_code, dc.json.verification_uri);
  let interval = Number(dc.json.interval ?? 5) * 1000;
  const deadline = Date.now() + Number(dc.json.expires_in ?? 900) * 1000;

  let ms: { access_token: string; refresh_token?: string } | null = null;
  while (ms === null) {
    if (Date.now() > deadline) throw new Error('Kod logowania wygasł — spróbuj ponownie.');
    await sleep(interval, signal);
    const r = await postForm(TOKEN_URL, {
      grant_type: 'urn:ietf:params:oauth:grant-type:device_code',
      client_id: id,
      device_code: dc.json.device_code,
    });
    if (r.ok) {
      ms = r.json as { access_token: string; refresh_token?: string };
      continue;
    }
    switch (r.json.error) {
      case 'authorization_pending':
        break;
      case 'slow_down':
        interval += 5000;
        break;
      case 'authorization_declined':
        throw new Error('Logowanie zostało odrzucone.');
      case 'expired_token':
        throw new Error('Kod logowania wygasł — spróbuj ponownie.');
      default:
        throw new Error(r.json.error_description ?? `Błąd logowania (${r.status}).`);
    }
  }
  const tokens: { access_token: string; refresh_token?: string } = ms;

  await xboxChain(tokens.access_token, tokens.refresh_token);
  const acc = getAccount();
  if (!acc) throw new Error('Nie udało się zapisać konta.');
  return acc;
}

/** Zwraca ważny token Minecrafta; w razie potrzeby odświeża sesję przez refresh token. */
export async function getValidSession(): Promise<{ name: string; uuid: string; token: string }> {
  const acc = getAccount();
  if (!acc) throw new Error('Zaloguj się kontem Microsoft (Ustawienia → Konto).');

  const s = getSecrets();
  if (s.mcAccessToken && s.mcExpiresAt && s.mcExpiresAt - Date.now() > 5 * 60_000) {
    return { name: acc.name, uuid: acc.uuid, token: s.mcAccessToken };
  }
  if (!s.msRefreshToken) throw new Error('Sesja wygasła — zaloguj się ponownie.');

  log('INFO', 'Odświeżam sesję Microsoft');
  if (s.msLive) {
    const lr = await postForm(LIVE_TOKEN, {
      client_id: LIVE_CLIENT_ID,
      grant_type: 'refresh_token',
      refresh_token: s.msRefreshToken,
      scope: LIVE_SCOPE,
    });
    if (!lr.ok || !lr.json.access_token) throw new Error('Sesja Microsoft wygasła — zaloguj się ponownie.');
    await xboxChain(lr.json.access_token, lr.json.refresh_token ?? s.msRefreshToken, true);
    const f = getSecrets();
    const c = getAccount();
    if (!f.mcAccessToken || !c) throw new Error('Nie udało się odświeżyć sesji.');
    return { name: c.name, uuid: c.uuid, token: f.mcAccessToken };
  }
  const r = await postForm(TOKEN_URL, {
    grant_type: 'refresh_token',
    client_id: clientId(),
    refresh_token: s.msRefreshToken,
    scope: SCOPE,
  });
  if (!r.ok) throw new Error('Sesja Microsoft wygasła — zaloguj się ponownie.');
  await xboxChain(r.json.access_token, r.json.refresh_token ?? s.msRefreshToken);

  const fresh = getSecrets();
  const current = getAccount();
  if (!fresh.mcAccessToken || !current) throw new Error('Nie udało się odświeżyć sesji.');
  return { name: current.name, uuid: current.uuid, token: fresh.mcAccessToken };
}

export function logout(): void {
  clearSession();
  log('INFO', 'Wylogowano');
}
