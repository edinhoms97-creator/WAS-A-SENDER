import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import vm from 'node:vm';
import XLSX from '@e965/xlsx';

const html = await readFile(new URL('../index.html', import.meta.url), 'utf8');
function sourceBetween(start, end) {
  const from = html.indexOf(start);
  const to = html.indexOf(end, from);
  assert.notEqual(from, -1, `missing function ${start}`);
  assert.notEqual(to, -1, `missing delimiter ${end}`);
  return html.slice(from, to);
}
let id = 0;
let importedCampaignItems = [];
let importedCampaignSelected = [];
const mockCampaign = { items: [], selected: [] };
const inputValues = new Map();
let lastToast = '';
let modalClosed = false;
const context = vm.createContext({
  window: { XLSX },
  AppStore: { campaign() { mockCampaign.items = importedCampaignItems; mockCampaign.selected = importedCampaignSelected; return mockCampaign; }, save() {} },
  phoneIdentity(value) { return String(value || '').replace(/\D/g, '').replace(/^55/, ''); },
  $(selector) { return inputValues.get(selector) || { value: '', textContent: '' }; },
  closeModal() { modalClosed = true; },
  renderCurrent() {},
  showToast(message) { lastToast = message; },
  formatPhone(raw) {
    const input = String(raw || '').trim();
    const plus = input.startsWith('+');
    let digits = input.replace(/\D/g, '');
    const international = digits.startsWith('00');
    if (international) digits = digits.slice(2);
    if (!plus && !international && (digits.length === 10 || digits.length === 11)) digits = `55${digits}`;
    return /^\d{10,15}$/.test(digits) ? digits : '';
  },
  makeId: () => `test-${++id}`
});
const functions = [
  sourceBetween('function csvRows(', '\nfunction consentValue('),
  sourceBetween('function consentValue(', '\nfunction headerMap('),
  sourceBetween('function headerMap(', '\nasync function readSpreadsheet('),
  sourceBetween('async function readSpreadsheet(', '\nasync function importList('),
  sourceBetween('function uniqueImportedItems(', '\nfunction showImportPreview('),
  sourceBetween('function toggleContactOptIn(', '\nfunction downloadBlob('),
  sourceBetween('function addContactFromForm(){', '\nfunction openAddContact(')
].join('\n');
vm.runInContext(functions, context, { filename: 'index.html:spreadsheet-functions' });
const csvRows = vm.runInContext('csvRows', context);
const rowsToItems = vm.runInContext('rowsToItems', context);
const readSpreadsheet = vm.runInContext('readSpreadsheet', context);
const parseContactPaste = vm.runInContext('parseContactPaste', context);
const uniqueImportedItems = vm.runInContext('uniqueImportedItems', context);
const toggleContactOptIn = vm.runInContext('toggleContactOptIn', context);
const addContactFromForm = vm.runInContext('addContactFromForm', context);

function spreadsheetFile(name, data) {
  const bytes = Buffer.from(data);
  return {
    name,
    size: bytes.length,
    async arrayBuffer() { return bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength); },
    async text() { return bytes.toString('utf8'); }
  };
}
function workbookBytes(rows, bookType) {
  const workbook = XLSX.utils.book_new();
  XLSX.utils.book_append_sheet(workbook, XLSX.utils.aoa_to_sheet(rows), 'Contatos');
  return XLSX.write(workbook, { bookType, type: 'buffer' });
}

test('offline CSV/TXT parser recognizes semicolon, comma, and tab separators for Chat and Groups', () => {
  const semicolonChat = rowsToItems(csvRows('numero;nome;consentimento\n5511999999999;Ana;sim'), 'chat');
  assert.equal(semicolonChat[0].number, '5511999999999');
  assert.equal(semicolonChat[0].consent, true);
  assert.equal(semicolonChat[0].optIn, true);

  const defaultOptIn = rowsToItems(csvRows('phone,name,company\n11977776666,Ana,Acme'), 'chat');
  assert.equal(defaultOptIn[0].number, '5511977776666');
  assert.equal(defaultOptIn[0].consent, true);
  assert.equal(defaultOptIn[0].variables.company, 'Acme');
  const explicitRefusal = rowsToItems(csvRows('phone,name,opt_in\n11977776666,Ana,não'), 'chat');
  const unspecifiedConsent = rowsToItems(csvRows('phone,name,opt_in\n11966665555,Bia,pendente'), 'chat');
  assert.equal(explicitRefusal[0].consent, false);
  assert.equal(explicitRefusal[0].optIn, false);
  assert.equal(unspecifiedConsent[0].consent, true);
  assert.equal(unspecifiedConsent[0].optIn, true);

  const commaGroups = rowsToItems(csvRows('nome,id_grupo,pode_enviar\nEquipe,120363000000000000@g.us,sim'), 'groups');
  assert.equal(commaGroups[0].groupId, '120363000000000000@g.us');
  assert.equal(commaGroups[0].canSend, 'Sim');

  const tabChat = rowsToItems(csvRows('telefone\tnome\tconsentimento\n5511988887777\tBruno\tnao'), 'chat');
  assert.equal(tabChat[0].name, 'Bruno');
  assert.equal(tabChat[0].consent, false);

  const txtGroups = rowsToItems(csvRows('nome\tid_grupo\tpode_enviar\nAvisos\t120363000000000001@g.us\tsim'), 'groups');
  assert.equal(txtGroups[0].name, 'Avisos');
  assert.equal(txtGroups[0].canSend, 'Sim');
});

test('bulk contact paste parses every newline across plain, comma, semicolon, and Excel tab formats', () => {
  const pasted = parseContactPaste('5511999999999, João\n5511888887777; Maria\n5511777776666\tCarlos\n5511666665555');
  assert.equal(pasted.length, 4);
  assert.deepEqual(Array.from(pasted, item => item.number), ['5511999999999', '5511888887777', '5511777776666', '5511666665555']);
  assert.deepEqual(Array.from(pasted, item => item.name), ['João', 'Maria', 'Carlos', 'Sem nome']);
  assert.ok(Array.from(pasted).every(item => item.consent === true && item.optIn === true));
});

test('manual multi-line add accepts separators, skips blanks and duplicates, and stays local', () => {
  importedCampaignItems = [{ id: 'existing', number: '5511999999999', consent: true, optIn: true }];
  importedCampaignSelected = ['existing'];
  inputValues.set('#newNumbers', { value: '5511999999999, Duplicate\n\n5511888887777; Ana\n5511777776666\tBruno\n5511666665555' });
  inputValues.set('#newName', { value: '' });
  inputValues.set('#newError', { textContent: '' });
  modalClosed = false;lastToast = '';
  assert.equal(addContactFromForm(), true);
  assert.deepEqual(Array.from(importedCampaignItems, item => item.number), ['5511999999999', '5511888887777', '5511777776666', '5511666665555']);
  assert.deepEqual(Array.from(importedCampaignItems.slice(1), item => item.name), ['Ana', 'Bruno', 'Sem nome']);
  assert.ok(importedCampaignItems.every(item => item.consent === true && item.optIn === true));
  assert.deepEqual(Array.from(mockCampaign.selected), ['existing', ...importedCampaignItems.slice(1).map(item => item.id)]);
  assert.equal(modalClosed, true);
  assert.match(lastToast, /3 contato\(s\) adicionado\(s\).*1 duplicado/);
  importedCampaignItems = [];importedCampaignSelected = [];inputValues.clear();
});

test('manual single-number add applies the optional fallback name', () => {
  importedCampaignItems = [];importedCampaignSelected = [];
  inputValues.set('#newNumbers', { value: '5511555554444' });
  inputValues.set('#newName', { value: 'Solo' });
  inputValues.set('#newError', { textContent: '' });
  assert.equal(addContactFromForm(), true);
  assert.equal(importedCampaignItems[0].name, 'Solo');
  assert.equal(importedCampaignItems[0].consent, true);
  importedCampaignItems = [];importedCampaignSelected = [];inputValues.clear();
});

test('bulk import deduplicates numbers against existing contacts and keeps the extra fields', () => {
  importedCampaignItems = [{ number: '5511999999999' }];
  const items = [
    { number: '5511888887777', variables: { company: 'Acme' } },
    { number: '11 88888 7777', variables: { company: 'Duplicate' } },
    { number: '5511999999999', variables: { company: 'Existing' } }
  ];
  const unique = uniqueImportedItems('chat', items);
  assert.equal(unique.length, 1);
  assert.equal(unique[0].number, '5511888887777');
  assert.equal(unique[0].variables.company, 'Acme');
  importedCampaignItems = [];
});

test('contact opt-in can be enabled or disabled without a blocking consent prompt', () => {
  importedCampaignItems = [{ id: 'contact-1', consent: false, optIn: false }];
  toggleContactOptIn('contact-1');
  assert.equal(importedCampaignItems[0].consent, true);
  assert.equal(importedCampaignItems[0].optIn, true);
  toggleContactOptIn('contact-1');
  assert.equal(importedCampaignItems[0].consent, false);
  assert.equal(importedCampaignItems[0].optIn, false);
  importedCampaignItems = [];
});

test('bundled SheetJS parser reads .xlsx in Chat and .xls in Groups', async () => {
  const xlsx = spreadsheetFile('chat.xlsx', workbookBytes([
    ['numero', 'nome', 'consentimento', 'empresa'],
    ['5511999999999', 'Ana planilha', 'sim', 'Acme']
  ], 'xlsx'));
  const chatRows = await readSpreadsheet(xlsx, 'xlsx');
  const chat = rowsToItems(chatRows, 'chat');
  assert.equal(chat.length, 1);
  assert.equal(chat[0].name, 'Ana planilha');
  assert.equal(chat[0].consent, true);
  assert.equal(chat[0].variables.empresa, 'Acme');

  const xls = spreadsheetFile('grupos.xls', workbookBytes([
    ['nome', 'id_grupo', 'pode_enviar'],
    ['Grupo da planilha', '120363000000000002@g.us', 'sim']
  ], 'xls'));
  const groupRows = await readSpreadsheet(xls, 'xls');
  const groups = rowsToItems(groupRows, 'groups');
  assert.equal(groups.length, 1);
  assert.equal(groups[0].name, 'Grupo da planilha');
  assert.equal(groups[0].canSend, 'Sim');
});

test('campaign review no longer blocks on a separate consent confirmation modal', () => {
  assert.doesNotMatch(html, /sendConsent|sendConsentError|Confirme a permissão de contato/);
  assert.match(html, /static payload\(type,campaign=AppStore\.campaign\(type\),scheduledAt=null\)/);
});

test('Chat and Groups campaign inputs share all required offline extensions', () => {
  const start = html.indexOf('function renderCampaign(type)');
  const end = html.indexOf('\nfunction smallButton(', start);
  const campaignView = html.slice(start, end);
  assert.equal((campaignView.match(/id="file-\$\{type\}"/g) || []).length, 2);
  assert.equal((campaignView.match(/\.csv,\.tsv,\.txt,\.xlsx,\.xls/g) || []).length, 2);
  assert.match(html, /input\.id==='file-chat'\|\|input\.id==='file-groups'.*await importList\(input\.id\.slice\(5\),file\)/);
});

test('manual contact dialog is multiline and documents comma, semicolon and tab names', () => {
  const start = html.indexOf('function openAddContact(){');
  const end = html.indexOf('\nfunction clearList(', start);
  assert.notEqual(start, -1);
  assert.notEqual(end, -1);
  const dialog = html.slice(start, end);
  assert.match(dialog, /<textarea[^>]*id="newNumbers"/);
  assert.match(dialog, /<\/textarea>/);
  assert.match(dialog, /número, nome/);
  assert.match(dialog, /número; nome/);
  assert.match(dialog, /tab/);
  const addStart = html.indexOf('function addContactFromForm(){');
  const addEnd = html.indexOf('\nfunction openAddContact(', addStart);
  const adder = html.slice(addStart, addEnd);
  assert.match(adder, /parseContactPaste\(raw\)/);
  assert.match(adder, /uniqueImportedItems\('chat',parsed\)/);
});

test('Add contact button no longer renders a duplicate plus label', () => {
  assert.match(html, /smallButton\('add-contact','plus','Adicionar'\)/);
  assert.doesNotMatch(html, /\+\s*\+\s*Adicionar/);
});
