import test from 'node:test';
import assert from 'node:assert/strict';
import {
  buildPairingCommand,
  copyText,
  launchTermux,
  normalizePhoneDigits,
  pollSessionStatus,
  SESSION_POLL_INTERVAL_MS,
  SESSION_POLL_TIMEOUT_MS
} from '../src/services/termux-bridge.mjs';

test('phone normalization converts Brazilian local numbers to digits with DDI and rejects invalid lengths', () => {
  assert.equal(normalizePhoneDigits('(11) 99999-9999'), '5511999999999');
  assert.equal(normalizePhoneDigits('5511988887777'), '5511988887777');
  assert.equal(normalizePhoneDigits('+1 (212) 555-1212'), '12125551212');
  assert.equal(normalizePhoneDigits('00 55 11 8888 7777'), '551188887777');
  assert.equal(normalizePhoneDigits('123'), '');
});

test('Termux pairing command is ready to paste and contains only the normalized phone', () => {
  assert.equal(
    buildPairingCommand('11 99999-9999'),
    `cd ~/was-worker && curl -sS -w '\\nHTTP %{http_code}\\n' -X POST http://127.0.0.1:3000/pair-code -H 'Content-Type: application/json' -d '{"phone":"5511999999999"}'`
  );
  assert.throws(() => buildPairingCommand('invalid'), /DDI e DDD/);
});

test('pairing polling uses 2.5 second cadence and stops immediately on connected', async () => {
  const seen = [];
  const delays = [];
  const statuses = [{ status: 'disconnected' }, { status: 'awaiting_code' }, { status: 'connected', phone: '5511999999999' }];
  const result = await pollSessionStatus(async () => statuses.shift(), {
    onStatus: status => seen.push(status.status),
    sleep: async ms => delays.push(ms),
    now: (() => { let value = 1_000; return () => value++; })()
  });
  assert.equal(result.connected, true);
  assert.equal(result.status.phone, '5511999999999');
  assert.deepEqual(seen, ['disconnected', 'awaiting_code', 'connected']);
  assert.deepEqual(delays, [SESSION_POLL_INTERVAL_MS, SESSION_POLL_INTERVAL_MS]);
  assert.equal(SESSION_POLL_TIMEOUT_MS, 90_000);
});

test('clipboard uses the Capacitor plugin and falls back to the Web Clipboard API', async () => {
  let nativeValue = '';
  assert.equal(await copyText('comando Termux', { clipboard: { async write(value) { nativeValue = value.string; } } }), 'capacitor');
  assert.equal(nativeValue, 'comando Termux');

  const descriptor = Object.getOwnPropertyDescriptor(globalThis, 'navigator');
  let webValue = '';
  Object.defineProperty(globalThis, 'navigator', { configurable: true, value: { clipboard: { async writeText(value) { webValue = value; } } } });
  try {
    assert.equal(await copyText('fallback web', { clipboard: null }), 'navigator');
    assert.equal(webValue, 'fallback web');
  } finally {
    if (descriptor) Object.defineProperty(globalThis, 'navigator', descriptor);
    else delete globalThis.navigator;
  }
});

test('native Termux launcher is preferred when available', async () => {
  let opened = false;
  const result = await launchTermux({ launcher: { async openTermux() { opened = true; } } });
  assert.equal(opened, true);
  assert.equal(result, 'native');
});

test('pairing command uses a single-quoted JSON payload safe for POSIX shell copy/paste', () => {
  const command = buildPairingCommand('5511999999999');
  assert.match(command, /curl -sS .* -X POST http:\/\/127\.0\.0\.1:3000\/pair-code/);
  assert.match(command, /-d '\{"phone":"5511999999999"\}'$/);
  assert.match(command, /HTTP %\{http_code\}/);
});

test('pairing command includes an optional token using shell-safe quoting', () => {
  const command = buildPairingCommand('5511999999999', "secret'quoted");
  assert.match(command, /-H 'Authorization: Bearer secret'\\''quoted'/);
  assert.match(command, /HTTP %\{http_code\}/);
});
