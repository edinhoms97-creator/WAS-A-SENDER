export const DEFAULT_WORKER_URL = 'http://127.0.0.1:3000';
export const TERMUX_INTENT_URI = 'intent://#Intent;package=com.termux;end';
export const SESSION_POLL_INTERVAL_MS = 2500;
export const SESSION_POLL_TIMEOUT_MS = 90_000;

export function normalizePhoneDigits(value) {
  const input = String(value ?? '').trim();
  const prefixedWithPlus = input.startsWith('+');
  let digits = input.replace(/\D/g, '');
  const prefixedWithInternationalExit = digits.startsWith('00');
  if (prefixedWithInternationalExit) digits = digits.slice(2);
  if (!prefixedWithPlus && !prefixedWithInternationalExit && (digits.length === 10 || digits.length === 11)) digits = `55${digits}`;
  return /^\d{10,15}$/.test(digits) ? digits : '';
}

function shellQuote(value) {
  return "'" + String(value).replace(/'/g, "'\\''") + "'";
}

export function buildPairingCommand(value, workerToken = '') {
  const phone = normalizePhoneDigits(value);
  if (!phone) throw new Error('Informe um número válido com DDI e DDD, usando apenas dígitos.');
  const authorization = String(workerToken || '').trim();
  const tokenHeader = authorization ? ` -H ${shellQuote(`Authorization: Bearer ${authorization}`)}` : '';
  return `cd ~/was-worker && curl -sS -w '\\nHTTP %{http_code}\\n' -X POST ${DEFAULT_WORKER_URL}/pair-code -H 'Content-Type: application/json'${tokenHeader} -d '${JSON.stringify({ phone })}'`;
}

export async function copyText(text, { clipboard = globalThis.Capacitor?.Plugins?.Clipboard } = {}) {
  if (clipboard?.write) {
    try {
      await clipboard.write({ string: String(text) });
      return 'capacitor';
    } catch {
      // Try the browser API below when the native clipboard bridge is unavailable.
    }
  }

  if (globalThis.navigator?.clipboard?.writeText) {
    try {
      await globalThis.navigator.clipboard.writeText(String(text));
      return 'navigator';
    } catch {
      // Some WebViews expose Clipboard API but deny it outside a user gesture.
    }
  }

  const doc = globalThis.document;
  if (doc?.createElement && doc?.execCommand) {
    const input = doc.createElement('textarea');
    input.value = String(text);
    input.setAttribute('readonly', '');
    input.style.position = 'fixed';
    input.style.opacity = '0';
    doc.body.append(input);
    input.select();
    const copied = doc.execCommand('copy');
    input.remove();
    if (copied) return 'execCommand';
  }
  throw new Error('Não foi possível copiar para a área de transferência.');
}

export async function launchTermux({ launcher = globalThis.Capacitor?.Plugins?.TermuxLauncher } = {}) {
  if (launcher?.openTermux) {
    await launcher.openTermux();
    return 'native';
  }

  if (globalThis.Capacitor?.getPlatform?.() === 'android' && globalThis.location) {
    globalThis.location.href = TERMUX_INTENT_URI;
    return 'intent';
  }

  return 'unavailable';
}

export async function pollSessionStatus(fetchStatus, {
  intervalMs = SESSION_POLL_INTERVAL_MS,
  timeoutMs = SESSION_POLL_TIMEOUT_MS,
  onStatus = () => {},
  onError = () => {},
  sleep = milliseconds => new Promise(resolve => setTimeout(resolve, milliseconds)),
  now = () => Date.now()
} = {}) {
  const deadline = now() + timeoutMs;
  let status = null;
  while (now() < deadline) {
    try {
      status = await fetchStatus();
      onStatus(status);
      if (String(status?.status || '').toLowerCase() === 'connected') return { connected: true, status };
    } catch (error) {
      onError(error);
    }
    const remaining = deadline - now();
    if (remaining <= 0) break;
    await sleep(Math.min(intervalMs, remaining));
  }
  return { connected: false, status };
}
