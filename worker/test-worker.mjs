import test from 'node:test';
import assert from 'node:assert/strict';
import { app, formatPairCode, normalizePhone, prepareCampaign, renderTemplate } from './index.js';

let server;
let baseUrl;
test.before(async () => {
  server = await new Promise((resolve, reject) => {
    const instance = app.listen(0, '127.0.0.1', () => resolve(instance));
    instance.once('error', reject);
  });
  baseUrl = `http://127.0.0.1:${server.address().port}`;
});
test.after(async () => {
  if (server) await new Promise(resolve => server.close(resolve));
});

test('pairing input requires digits with an international dialing code', () => {
  assert.equal(normalizePhone('5511999999999'), '5511999999999');
  assert.throws(() => normalizePhone('+5511999999999'), /apenas com dígitos/);
  assert.throws(() => normalizePhone('123'), /10 a 15 dígitos/);
});

test('pairing code formatting is exactly eight numeric digits', () => {
  assert.equal(formatPairCode('12345678'), '1234-5678');
  assert.equal(formatPairCode('1234-5678'), '1234-5678');
  assert.throws(() => formatPairCode('ABCD1234'), /código numérico/);
  assert.throws(() => formatPairCode('1234'), /código numérico/);
});

test('campaign payload fails closed without consent and validates contact opt-in', () => {
  const base = {
    mode: 'chat', consent_confirmed: true,
    recipients: [{ number: '5511999999999', name: 'Contato', consent: true }],
    messages: [{ text: 'Olá {nome}, {saudacao} às {hora}. {random_num}', poll: { question: '', options: [] } }],
    delays: { min: 8, max: 15, batch: 15, pause: 60 }
  };
  assert.equal(prepareCampaign(base).recipients.length, 1);
  assert.throws(() => prepareCampaign({ ...base, consent_confirmed: false }), /Confirme a autorização/);
  assert.throws(() => prepareCampaign({ ...base, recipients: [{ ...base.recipients[0], consent: false }] }), /opt-in confirmado/);
});

test('attachment-only campaigns are accepted with opt-in and bounded data URLs', () => {
  const base = {
    mode: 'chat', consent_confirmed: true,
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
    mode: 'groups', consent_confirmed: true,
    recipients: [{ name: 'Grupo', group_id: '120363000000000000@g.us', can_send: true }],
    messages: [{ text: 'Aviso autorizado', poll: null }], delays: {}
  };
  assert.equal(prepareCampaign(base).recipients[0].groupId, '120363000000000000@g.us');
  assert.throws(() => prepareCampaign({ ...base, recipients: [{ ...base.recipients[0], can_send: false }] }), /autorização para o grupo/);
  assert.throws(() => prepareCampaign({ ...base, recipients: [{ ...base.recipients[0], group_id: 'not-a-group' }] }), /ID de grupo inválido/);
});

test('template replacement uses only the supported campaign variables', () => {
  const output = renderTemplate('Olá {nome} ({numero}) · {data} {hora} · {saudacao} · {grupo} · {random_num}', {
    name: 'Ana', number: '5511999999999', groupId: '120363000000000000@g.us'
  }, new Date('2026-12-17T15:00:00-03:00'));
  assert.match(output, /Olá Ana \(5511999999999\)/);
  assert.match(output, /Boa tarde/);
  assert.match(output, /Boa tarde · Ana/);
  assert.match(output, /\b\d{4}\b/);
});

test('local health and session status endpoints respond without sample records', async () => {
  const health = await fetch(`${baseUrl}/healthz`).then(response => response.json());
  const session = await fetch(`${baseUrl}/session/status`).then(response => response.json());
  assert.equal(health.ok, true);
  assert.equal(session.status, 'disconnected');
  assert.equal(session.phone, null);
  assert.equal(session.name, null);
});

test('pair, group and campaign operations fail with clear errors before a real session exists', async () => {
  const invalidPair = await fetch(`${baseUrl}/pair-code`, {
    method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ phone: '+5511999999999' })
  });
  assert.equal(invalidPair.status, 400);

  const groups = await fetch(`${baseUrl}/groups`);
  assert.equal(groups.status, 409);

  const campaign = await fetch(`${baseUrl}/campaigns/start`, {
    method: 'POST', headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ mode: 'chat', consent_confirmed: true, recipients: [{ number: '5511999999999', consent: true }], messages: [{ text: 'Teste autorizado' }] })
  });
  assert.equal(campaign.status, 409);
});
