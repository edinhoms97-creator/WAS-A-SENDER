import test from 'node:test';
import assert from 'node:assert/strict';
import WasGroupToolsCore from '../windows/group-tools-core.js';

const inviteA = 'AAAAAAAAAAAAAAAAAAAAAA';
const inviteB = 'BBBBBBBBBBBBBBBBBBBBBB';

test('collector extracts only WhatsApp invite URLs and normalizes the legacy /invite path', () => {
  const source = `Result: http://chat.whatsapp.com/invite/${inviteA}.\nIgnore https://example.com/${inviteB}\nhttps://chat.whatsapp.com/${inviteB}`;
  const links = WasGroupToolsCore.extractInviteLinks(source);
  assert.equal(links.length, 2);
  assert.equal(links[0].code, inviteA);
  assert.equal(links[0].url, `https://chat.whatsapp.com/${inviteA}`);
  assert.equal(links[1].code, inviteB);
});

test('group-name search matches the extension query and supports ten-result Google pages', () => {
  const query = WasGroupToolsCore.buildGroupSearchQuery('www.facebook.com', '  Clube   de fotografia  ');
  assert.equal(query, 'site:www.facebook.com Clube de fotografia https://chat.whatsapp.com');
  assert.equal(
    WasGroupToolsCore.buildGroupSearchUrl('www.facebook.com', 'Clube de fotografia', 1),
    'https://www.google.com/search?q=site%3Awww.facebook.com%20Clube%20de%20fotografia%20https%3A%2F%2Fchat.whatsapp.com&num=10&start=0'
  );
  assert.equal(new URL(WasGroupToolsCore.buildGroupSearchUrl('www.facebook.com', 'Clube de fotografia', 3)).searchParams.get('start'), '20');
  assert.equal(WasGroupToolsCore.normalizeSearchDomain('https://groups.example.com/'), 'groups.example.com');
  assert.throws(() => WasGroupToolsCore.buildGroupSearchQuery('bad domain', 'Esportes'), /domínio válido/);
  assert.throws(() => WasGroupToolsCore.buildGroupSearchQuery('www.facebook.com', ''), /nome do grupo/);
  assert.throws(() => WasGroupToolsCore.buildGroupSearchUrl('www.facebook.com', 'Esportes', 100), /entre 1 e 99/);
  assert.throws(() => WasGroupToolsCore.buildGroupSearchUrl('www.facebook.com', 'Esportes', '3.5'), /inteiro entre 1 e 99/);
  assert.throws(() => WasGroupToolsCore.buildGroupSearchUrl('www.facebook.com', 'Esportes', '3pages'), /inteiro entre 1 e 99/);
});

test('invite validator distinguishes valid format, duplicate, and malformed input without network checks', () => {
  const result = WasGroupToolsCore.validateInviteLines([
    `https://chat.whatsapp.com/${inviteA}`,
    `https://chat.whatsapp.com/${inviteA}`,
    'https://chat.whatsapp.com/too-short'
  ].join('\n'));
  assert.equal(result.valid, 1);
  assert.equal(result.duplicates, 1);
  assert.equal(result.invalid, 1);
  assert.equal(result.total, 3);
  assert.equal(result.rows[0].status, 'formato válido');
  assert.equal(result.rows[1].status, 'duplicado');
  assert.equal(result.rows[2].status, 'formato inválido');
});

test('CSV and TXT import support Was a Sender phone fields, separators, quoted data, and deduplication', () => {
  const csv = '\uFEFFnumero;nome;consentimento;nicho;ddi\r\n5511999999999;"Ana; Silva";sim;Esportes;55\r\n5511999999999;Ana duplicada;sim;Esportes;55\r\nabc;Inválido;sim;Esportes;55';
  const importedCsv = WasGroupToolsCore.parseContacts(csv, 'csv');
  assert.equal(importedCsv.contacts.length, 1);
  assert.equal(importedCsv.contacts[0].number, '5511999999999');
  assert.equal(importedCsv.contacts[0].name, 'Ana; Silva');
  assert.equal(importedCsv.contacts[0].consent, true);
  assert.equal(importedCsv.contacts[0].niche, 'Esportes');
  assert.equal(importedCsv.contacts[0].ddi, '55');
  assert.equal(importedCsv.duplicates, 1);
  assert.equal(importedCsv.skipped, 1);

  const importedTxt = WasGroupToolsCore.parseContacts('5511888887777\r\n5511777776666', 'txt');
  assert.equal(importedTxt.contacts.length, 2);
  assert.equal(importedTxt.contacts[0].consent, null);
  assert.equal(importedTxt.contacts[1].number, '5511777776666');
});

test('JSON import accepts contact arrays and Was a Sender backup envelopes', () => {
  const list = WasGroupToolsCore.parseContacts(JSON.stringify([
    { number: '+55 (11) 99999-9999', name: 'Ana', consent: true, niche: 'Esportes', ddi: '+55' },
    { number: '11988887777', name: 'Sem DDI', consent: false }
  ]), 'json');
  assert.equal(list.contacts.length, 2);
  assert.equal(list.contacts[0].number, '5511999999999');
  assert.equal(list.contacts[0].ddi, '55');
  assert.equal(list.contacts[1].consent, false);

  const exported = WasGroupToolsCore.serializeContacts(list.contacts.slice(0, 1), 'json');
  const roundTrip = WasGroupToolsCore.parseContacts(exported, 'json');
  assert.equal(roundTrip.contacts.length, 1);
  assert.equal(roundTrip.contacts[0].number, list.contacts[0].number);
  assert.equal(roundTrip.contacts[0].consent, true);
  assert.equal(roundTrip.contacts[0].niche, 'Esportes');
});

test('niche/DDI filters use explicit country code or the phone prefix and can require opt-in', () => {
  const contacts = WasGroupToolsCore.parseContacts([
    'numero;nome;consentimento;nicho;ddi',
    '5511999999999;Ana;sim;Esportes;55',
    '441234567890;Bob;sim;Esportes;44',
    '5511888887777;Caio;pendente;Esportes;55',
    '5511777776666;Dora;sim;Moda;55'
  ].join('\n'), 'csv').contacts;
  const filtered = WasGroupToolsCore.filterContacts(contacts, { niche: 'sport', ddi: '+55', onlyConsented: true });
  assert.equal(filtered.length, 1);
  assert.equal(filtered[0].name, 'Ana');
  const prefixOnly = WasGroupToolsCore.filterContacts([
    { number: '5511999999999', name: 'Prefixo', ddi: '', niche: 'x', consent: true }
  ], { ddi: '55' });
  assert.equal(prefixOnly.length, 1);
});

test('queue rotation wraps cleanly and never repeats an item inside a batch', () => {
  const items = [{ id: 'a' }, { id: 'b' }, { id: 'c' }];
  const first = WasGroupToolsCore.rotateQueue(items, 2, 0);
  const second = WasGroupToolsCore.rotateQueue(items, 2, first.cursor);
  assert.deepEqual(first.batch.map(item => item.id), ['a', 'b']);
  assert.deepEqual(second.batch.map(item => item.id), ['c', 'a']);
  assert.equal(second.cursor, 1);
  assert.equal(WasGroupToolsCore.rotateQueue([], 3, 0).batch.length, 0);
});

test('CSV, TXT, and JSON exporters produce Was a Sender-compatible contact fields', () => {
  const contacts = [{ id: 'c1', number: '5511999999999', name: 'Ana; Silva', consent: true, niche: 'Esportes', ddi: '55' }];
  const csv = WasGroupToolsCore.serializeContacts(contacts, 'csv');
  assert.match(csv, /numero.*nome.*consentimento.*nicho.*ddi/);
  assert.match(csv, /"5511999999999";"Ana; Silva";"sim"/);
  const protectedCsv = WasGroupToolsCore.serializeContacts([{ number: '5511999999999', name: '=SUM(1,1)' }], 'csv');
  assert.match(protectedCsv, /"5511999999999";"'=SUM\(1,1\)"/);
  assert.equal(WasGroupToolsCore.serializeContacts(contacts, 'txt'), '5511999999999\r\n');
  const json = JSON.parse(WasGroupToolsCore.serializeContacts(contacts, 'json'));
  assert.equal(json.app, 'WAS A SENDER');
  assert.equal(json.format, 'was-backup');
  assert.equal(json.data.campaigns.chat.items[0].number, '5511999999999');
  assert.equal(json.data.campaigns.chat.items[0].consent, true);
  assert.equal(json.data.campaigns.chat.items[0].variables.nicho, 'Esportes');
  assert.equal(json.data.campaigns.groups.items.length, 0);
});
