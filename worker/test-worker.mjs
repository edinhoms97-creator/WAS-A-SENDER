import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtemp, readFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { app, formatPairCode, normalizePhone, normalizeMediaUrl as normalizeWorkerMediaUrl, prepareCampaign, renderTemplate } from './index.js';
import { app as termuxApp, formatPairCode as formatTermuxPairCode, logWorkerError, normalizeMediaUrl as normalizeTermuxMediaUrl, normalizeSendDestination, prepareCampaign as prepareTermuxCampaign, renderTemplate as renderTermuxTemplate, resolveSendJid, sendEndpoint as sendTermuxEndpoint } from './termux-index.js';

let server, termuxServer;
let baseUrl, termuxUrl;
test.before(async () => {
  [server, termuxServer] = await Promise.all([app, termuxApp].map(application => new Promise((resolve, reject) => {
    const instance = application.listen(0, '127.0.0.1', () => resolve(instance));
    instance.once('error', reject);
  })));
  baseUrl = `http://127.0.0.1:${server.address().port}`;
  termuxUrl = `http://127.0.0.1:${termuxServer.address().port}`;
});
test.after(async () => {
  await Promise.all([server, termuxServer].filter(Boolean).map(instance => new Promise(resolve => instance.close(resolve))));
});

test('pairing input requires digits with an international dialing code', () => {
  assert.equal(normalizePhone('5511999999999'), '5511999999999');
  assert.throws(() => normalizePhone('+5511999999999'), /apenas com dígitos/);
  assert.throws(() => normalizePhone('123'), /10 a 15 dígitos/);
});

test('pairing code formatting accepts Baileys alphanumeric codes and groups them for display', () => {
  assert.equal(formatPairCode('89GVC3XB'), '89GV-C3XB');
  assert.equal(formatPairCode('89gv-c3xb'), '89GV-C3XB');
  assert.equal(formatTermuxPairCode('89GVC3XB'), '89GV-C3XB');
  assert.throws(() => formatPairCode('1234'), /8 caracteres/);
  assert.throws(() => formatTermuxPairCode('abc'), /8 caracteres/);
});

test('campaign starts without a blocking confirmation modal but still validates each contact opt-in', () => {
  const base = {
    mode: 'chat',
    recipients: [{ number: '5511999999999', name: 'Contato', consent: true, variables: { empresa: 'Acme' } }],
    messages: [{ text: 'Olá {nome}, {saudacao} às {hora}. {random_num} · {empresa}', poll: { question: '', options: [] } }],
    delays: { min: 8, max: 15, batch: 15, pause: 60 }
  };
  assert.equal(prepareCampaign(base).recipients.length, 1);
  assert.equal(prepareCampaign({ ...base, consent_confirmed: false }).recipients.length, 1);
  assert.equal(prepareTermuxCampaign(base).recipients.length, 1);
  assert.throws(() => prepareCampaign({ ...base, recipients: [{ ...base.recipients[0], consent: false }] }), /opt-in confirmado/);
  assert.throws(() => prepareTermuxCampaign({ ...base, recipients: [{ ...base.recipients[0], consent: false }] }), /opt-in inválido/);
  assert.equal(prepareTermuxCampaign(base).recipients[0].variables.empresa, 'Acme');
  assert.match(renderTermuxTemplate('Olá {empresa}', prepareTermuxCampaign(base).recipients[0]), /Olá Acme/);
});

test('attachment-only campaigns are accepted with opt-in and bounded data URLs', () => {
  const base = {
    mode: 'chat',
    recipients: [{ number: '5511999999999', name: 'Contato', consent: true }],
    messages: [], attachment: { type: 'doc', name: 'aviso.txt', mime: 'text/plain', data_url: 'data:text/plain;base64,SGVsbG8=' }
  };
  const prepared = prepareCampaign(base);
  assert.equal(prepared.messages.length, 1);
  assert.equal(prepared.messages[0].text, '');
  assert.equal(prepared.attachment.buffer.toString(), 'Hello');
  assert.throws(() => prepareCampaign({ ...base, recipients: [{ ...base.recipients[0], consent: false }] }), /opt-in confirmado/);
});

test('group campaigns require an explicit permission flag and group JID', () => {
  const base = {
    mode: 'groups',
    recipients: [{ name: 'Grupo', group_id: '120363000000000000@g.us', can_send: true }],
    messages: [{ text: 'Aviso autorizado', poll: null }], delays: {}
  };
  assert.equal(prepareCampaign(base).recipients[0].groupId, '120363000000000000@g.us');
  assert.throws(() => prepareCampaign({ ...base, recipients: [{ ...base.recipients[0], can_send: false }] }), /autorização para o grupo/);
  assert.throws(() => prepareCampaign({ ...base, recipients: [{ ...base.recipients[0], group_id: 'not-a-group' }] }), /ID de grupo inválido/);
});

test('template replacement uses only the supported campaign variables', () => {
  const output = renderTemplate('Olá {nome} ({numero}) · {data} {hora} · {saudacao} · {grupo} · {random_num} · {empresa}', {
    name: 'Ana', number: '5511999999999', groupId: '120363000000000000@g.us', variables: { empresa: 'Acme' }
  }, new Date('2026-12-17T15:00:00-03:00'));
  assert.match(output, /Olá Ana \(5511999999999\)/);
  assert.match(output, /Boa tarde/);
  assert.match(output, /Boa tarde · Ana/);
  assert.match(output, /\b\d{4}\b/);
  assert.match(output, /Acme$/);
});

test('local health and session status endpoints respond without sample records', async () => {
  const health = await fetch(`${baseUrl}/healthz`).then(response => response.json());
  const session = await fetch(`${baseUrl}/session/status`).then(response => response.json());
  assert.equal(health.ok, true);
  assert.equal(session.status, 'disconnected');
  assert.equal(session.phone, null);
  assert.equal(session.name, null);
});

test('POST /send always returns the documented result shape for validation and disconnected-session errors', async () => {
  const headers = { 'content-type': 'application/json', ...(process.env.WORKER_TOKEN ? { Authorization: `Bearer ${process.env.WORKER_TOKEN}` } : {}) };
  for (const url of [baseUrl, termuxUrl]) {
    const malformed = await fetch(`${url}/send`, { method: 'POST', headers, body: '{' });
    assert.equal(malformed.status, 400);
    const malformedBody = await malformed.json();
    assert.equal(malformedBody.ok, false);
    assert.equal(typeof malformedBody.error, 'string');

    const invalid = await fetch(`${url}/send`, { method: 'POST', headers, body: JSON.stringify({ phone: 'invalid', message: 'Teste' }) });
    assert.equal(invalid.status, 400);
    const invalidBody = await invalid.json();
    assert.equal(invalidBody.ok, false);
    assert.equal(typeof invalidBody.error, 'string');
    if (url === termuxUrl) assert.equal(typeof invalidBody.code, 'string');
    else assert.deepEqual(Object.keys(invalidBody).sort(), ['error', 'ok']);

    const disconnected = await fetch(`${url}/send`, { method: 'POST', headers, body: JSON.stringify({ phone: '5511999999999', message: 'Teste autorizado' }) });
    assert.equal(disconnected.status, 409);
    const disconnectedBody = await disconnected.json();
    assert.equal(disconnectedBody.ok, false);
    assert.match(disconnectedBody.error, /Pareie uma conta/);
    if (url === termuxUrl) assert.equal(typeof disconnectedBody.code, 'string');
    else assert.deepEqual(Object.keys(disconnectedBody).sort(), ['error', 'ok']);
  }
});

test('worker CORS explicitly permits Capacitor, localhost, and loopback origins', async () => {
  for (const base of [baseUrl, termuxUrl]) {
    for (const origin of ['capacitor://localhost', 'http://localhost', 'http://127.0.0.1']) {
      const response = await fetch(`${base}/session/status`, { method: 'OPTIONS', headers: { Origin: origin, 'Access-Control-Request-Method': 'GET' } });
      assert.equal(response.headers.get('access-control-allow-origin'), origin);
    }
  }
});

test('direct media URLs reject insecure or local targets before any send', () => {
  for (const normalize of [normalizeWorkerMediaUrl, normalizeTermuxMediaUrl]) {
    assert.throws(() => normalize('http://example.com/image.png'), /HTTPS/);
    assert.throws(() => normalize('https://127.0.0.1/private.png'), /pública/);
    assert.match(normalize('https://cdn.example.org/image.png'), /^https:/);
  }
});

test('Termux destination normalization resolves phones and rejects LIDs or non-phone JIDs', async () => {
  const normalized = normalizeSendDestination('5511999999999');
  assert.equal(normalized.jid, '5511999999999@s.whatsapp.net');
  assert.equal(normalized.phone, '5511999999999');
  const plain = await resolveSendJid({ onWhatsApp: async phone => [{ jid: `${phone}@s.whatsapp.net`, exists: true }] }, normalized);
  assert.equal(plain, '5511999999999@s.whatsapp.net');

  const explicit = normalizeSendDestination('5511999999999@s.whatsapp.net');
  const linked = await resolveSendJid({ onWhatsApp: async phone => [{ jid: '123456789012345@lid', exists: true }] }, explicit);
  assert.equal(linked, '123456789012345@lid');

  const directLid = normalizeSendDestination('123456789012345@lid');
  assert.equal(directLid.jid, '123456789012345@lid');
  let sentJid = '';
  const jidSend = await sendTermuxEndpoint({ jid: directLid.jid, message: 'LID destination test' }, {
    client: { async sendMessage(jid) { sentJid = jid; return { key: { id: 'lid-send-id' } }; } },
    logger: async () => {}
  });
  assert.equal(jidSend.status, 200);
  assert.equal(jidSend.body.messageId, 'lid-send-id');
  assert.equal(sentJid, directLid.jid);
  assert.throws(() => normalizeSendDestination('group@g.us'), /destinatários individuais/);
  assert.throws(() => normalizeSendDestination('not-a-phone'), /número válido/);
  await assert.rejects(() => resolveSendJid({ onWhatsApp: async () => [{ jid: '5511999999999@s.whatsapp.net', exists: false }] }, normalized), error => error.code === 'WHATSAPP_NUMBER_NOT_REGISTERED' && error.status === 404);
});

test('Termux worker diagnostic logs preserve the full error and can target a temp directory', async () => {
  const root = await mkdtemp(path.join(tmpdir(), 'was-worker-test-'));
  const cause = Object.assign(new Error('Baileys send rejected'), { code: 'SEND_REJECTED', stack: 'Error: Baileys send rejected\\n    at test-worker' });
  try {
    const record = await logWorkerError('POST /send', cause, { status: 502, phone: '5511999999999' }, path.join(root, 'worker.log'));
    const lines = (await readFile(path.join(root, 'worker.log'), 'utf8')).trim().split(/\r?\n/);
    const logged = JSON.parse(lines.at(-1));
    assert.equal(record.error.code, 'SEND_REJECTED');
    assert.equal(logged.error.message, 'Baileys send rejected');
    assert.match(logged.error.stack, /test-worker/);
    assert.equal(logged.context.phone, '5511999999999');
    assert.equal(logged.context.status, 502);
  } finally { await rm(root, { recursive: true, force: true }); }
});

test('Termux GET /groups exposes explicit participant/contact/conversation tool data or an explicit session error', async () => {
  const response = await fetch(`${termuxUrl}/groups`);
  assert.equal(response.status, 409);
  const result = await response.json();
  assert.equal(typeof result.error, 'string');
  assert.equal(result.code, 'SESSION_NOT_CONNECTED');
});

test('all app tool routes avoid 404 and unsupported tools return descriptive 501 responses', async () => {
  const headers = { 'content-type': 'application/json', ...(process.env.WORKER_TOKEN ? { Authorization: `Bearer ${process.env.WORKER_TOKEN}` } : {}) };
  const implemented = new Set(['e1', 'e2', 'e4', 'g4', 'a2', 'a3', 'a4', 'a5', 'l5']);
  const toolIds = ['e1','e2','e3','e4','e5','g1','g2','g3','g4','g5','a1','a2','a3','a4','a5','l1','l2','l3','l4','l5'];
  for (const id of toolIds) {
    const payload = id === 'e1' ? { group_id: '120363000000000000@g.us' } : {};
    const response = await fetch(`${termuxUrl}/v1/tools/${id}`, { method: 'POST', headers, body: JSON.stringify(payload) });
    const result = await response.json();
    assert.notEqual(response.status, 404, `/v1/tools/${id} must not be a misleading 404`);
    if (implemented.has(id)) {
      assert.notEqual(response.status, 501, `tool ${id} is handled by the worker`);
      assert.equal(typeof result.error === 'string' || typeof result.message === 'string', true, `tool ${id} should explain its result`);
    } else {
      assert.equal(response.status, 501, `tool ${id} must explicitly report not implemented`);
      assert.deepEqual(result, { ok: false, error: 'Endpoint não implementado no worker' });
    }
  }
  const invalidGroup = await fetch(`${termuxUrl}/v1/tools/e1`, { method: 'POST', headers, body: JSON.stringify({ group_id: 'invalid' }) });
  assert.equal(invalidGroup.status, 400);
  assert.match((await invalidGroup.json()).error, /ID de grupo válido/);

  const unknown = await fetch(`${termuxUrl}/v1/tools/extractor/unsupported`, { headers });
  assert.equal(unknown.status, 501);
  assert.match(unknown.headers.get('content-type') || '', /application\/json/);
  assert.deepEqual(await unknown.json(), { ok: false, error: 'Endpoint não implementado no worker' });
});

test('Termux send endpoint returns structured diagnostics and logs full Baileys errors', async () => {
  const logCalls = [];
  const sock = {
    user: { id: '5511999999999@s.whatsapp.net' },
    onWhatsApp: async phone => [{ jid: `${phone}@s.whatsapp.net`, exists: true }],
    sendMessage: async () => { throw Object.assign(new Error('Baileys boom'), { code: 'SEND_BOOM', stack: 'Error: Baileys boom\n    at mock.sendMessage' }); }
  };
  const consoleErrors = [];
  const previousConsoleError = console.error;
  console.error = (...args) => consoleErrors.push(args);
  let response;
  try {
    response = await sendTermuxEndpoint({ phone: '5511888888888', message: 'diagnostic test' }, {
      client: sock,
      logger: async (...args) => logCalls.push(args),
      context: { userAgent: 'test' }
    });
  } finally { console.error = previousConsoleError; }
  assert.equal(response.status, 502);
  assert.equal(consoleErrors[0][0], '[worker] POST /send');
  assert.match(consoleErrors[0][1].stack, /Baileys boom/);
  assert.match(consoleErrors[0][2].cause.stack, /mock.sendMessage/);
  assert.match(consoleErrors[0][2].details, /mock.sendMessage/);
  assert.equal(response.body.ok, false);
  assert.equal(response.body.code, 'SEND_BOOM');
  assert.match(response.body.error, /Baileys boom/);
  assert.match(response.body.details, /mock.sendMessage/);
  assert.deepEqual(Object.keys(response.body).sort(), ['code', 'details', 'error', 'ok']);
  assert.equal(logCalls.length, 1);
  assert.equal(logCalls[0][0], 'POST /send');
  assert.equal(logCalls[0][2].status, 502);
  assert.equal(logCalls[0][2].userAgent, 'test');
  assert.equal(logCalls[0][1].cause.message, 'Baileys boom');
});

test('unexpected POST /send failures return an explicit 500 error envelope and log the error', async () => {
  const consoleErrors = [];
  const previousConsoleError = console.error;
  console.error = (...args) => consoleErrors.push(args);
  let response;
  try {
    const payload = new Proxy({}, { get() { throw new Error('Unexpected internal send failure'); } });
    response = await sendTermuxEndpoint(payload, { logger: async () => {} });
  } finally { console.error = previousConsoleError; }
  assert.equal(response.status, 500);
  assert.deepEqual(response.body, { ok: false, error: 'Unexpected internal send failure', code: 'WORKER_SEND_FAILED' });
  assert.equal(consoleErrors[0][0], '[worker] POST /send');
  assert.match(consoleErrors[0][1].stack, /Unexpected internal send failure/);
});

test('pair, group and campaign operations fail with clear errors before a real session exists', async () => {
  const invalidPair = await fetch(`${baseUrl}/pair-code`, {
    method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ phone: '+5511999999999' })
  });
  assert.equal(invalidPair.status, 400);

  const invalidTermuxPair = await fetch(`${termuxUrl}/pair-code`, {
    method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ phone: '123' })
  });
  assert.equal(invalidTermuxPair.status, 400);
  const invalidTermuxPairBody = await invalidTermuxPair.json();
  assert.equal(invalidTermuxPairBody.code, 'INVALID_PHONE');
  assert.equal(typeof invalidTermuxPairBody.error, 'string');

  const groups = await fetch(`${baseUrl}/groups`);
  assert.equal(groups.status, 409);

  const campaign = await fetch(`${baseUrl}/campaigns/start`, {
    method: 'POST', headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ mode: 'chat', recipients: [{ number: '5511999999999', consent: true }], messages: [{ text: 'Teste autorizado' }] })
  });
  assert.equal(campaign.status, 409);
});
