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
const context = vm.createContext({
  window: { XLSX },
  formatPhone(raw) {
    const digits = String(raw || '').replace(/\D/g, '');
    if (digits.length < 10 || digits.length > 15) return '';
    if (digits.startsWith('55') && (digits.length === 12 || digits.length === 13)) return `+55 ${digits.slice(2, 4)} ${digits.slice(4, -4)}-${digits.slice(-4)}`;
    if (digits.length === 10 || digits.length === 11) return `+55 ${digits.slice(0, 2)} ${digits.slice(2, -4)}-${digits.slice(-4)}`;
    return `+${digits}`;
  },
  makeId: () => `test-${++id}`
});
const functions = [
  sourceBetween('function csvRows(', '\nfunction consentValue('),
  sourceBetween('function consentValue(', '\nfunction headerMap('),
  sourceBetween('function headerMap(', '\nasync function readSpreadsheet('),
  sourceBetween('async function readSpreadsheet(', '\nasync function importList(')
].join('\n');
vm.runInContext(functions, context, { filename: 'index.html:spreadsheet-functions' });
const csvRows = vm.runInContext('csvRows', context);
const rowsToItems = vm.runInContext('rowsToItems', context);
const readSpreadsheet = vm.runInContext('readSpreadsheet', context);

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
  assert.equal(semicolonChat[0].number, '+55 11 99999-9999');
  assert.equal(semicolonChat[0].consent, true);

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

test('bundled SheetJS parser reads .xlsx in Chat and .xls in Groups', async () => {
  const xlsx = spreadsheetFile('chat.xlsx', workbookBytes([
    ['numero', 'nome', 'consentimento'],
    ['5511999999999', 'Ana planilha', 'sim']
  ], 'xlsx'));
  const chatRows = await readSpreadsheet(xlsx, 'xlsx');
  const chat = rowsToItems(chatRows, 'chat');
  assert.equal(chat.length, 1);
  assert.equal(chat[0].name, 'Ana planilha');
  assert.equal(chat[0].consent, true);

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

test('Chat and Groups campaign inputs share all required offline extensions', () => {
  const start = html.indexOf('function renderCampaign(type)');
  const end = html.indexOf('\nfunction smallButton(', start);
  const campaignView = html.slice(start, end);
  assert.equal((campaignView.match(/id="file-\$\{type\}"/g) || []).length, 2);
  assert.equal((campaignView.match(/\.csv,\.tsv,\.txt,\.xlsx,\.xls/g) || []).length, 2);
  assert.match(html, /input\.id==='file-chat'\|\|input\.id==='file-groups'.*await importList\(input\.id\.slice\(5\),file\)/);
});

test('Add contact button no longer renders a duplicate plus label', () => {
  assert.match(html, /smallButton\('add-contact','plus','Adicionar'\)/);
  assert.doesNotMatch(html, /\+\s*\+\s*Adicionar/);
});
