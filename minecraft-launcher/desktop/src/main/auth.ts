// Logowanie kontem Microsoft: OAuth 2.0 Device Code → Xbox Live → XSTS → Minecraft Services.
// Wymaga Azure Client ID (rejestracja aplikacji, konta osobiste, dozwolony publiczny klient).
// Instrukcja: desktop/README.md.

import { AccountInfo } from '../shared/types';
import { requestJson } from './net';
import { log } from './logger';
import { clearSession, getAccount, getSecrets, getSettings, setSession } from './store';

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

function clientId(): string {
  const id = getSettings().msClientId.trim();
  if (!id) {
    throw new Error('Brak Azure Client ID. Wpisz go w Ustawieniach → Konto (instrukcja w desktop/README.md).');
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

async function xboxChain(msAccess: string, msRefresh: string | undefined): Promise<void> {
  const xbl = await requestJson('https://user.auth.xboxlive.com/user/authenticate', {
    method: 'POST',
    headers: JSON_HEADERS,
    body: JSON.stringify({
      Properties: { AuthMethod: 'RPS', SiteName: 'user.auth.xboxlive.com', RpsTicket: `d=${msAccess}` },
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
  });
  log('INFO', `Zalogowano jako ${account.name}`);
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
