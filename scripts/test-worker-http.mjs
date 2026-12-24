import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import vm from 'node:vm';

const html = await readFile(new URL('../index.html', import.meta.url), 'utf8');
const errorStart = html.indexOf('class WorkerHttpError');
const errorEnd = html.indexOf('\nconst LEGACY_SAMPLE_MESSAGES', errorStart);
const workerStart = html.indexOf('class WorkerService{');
const workerEnd = html.indexOf('\nclass SessionService', workerStart);
assert.notEqual(errorStart, -1, 'WorkerHttpError should exist in the app');
assert.notEqual(errorEnd, -1, 'WorkerHttpError helpers should end before AppState');
assert.notEqual(workerStart, -1, 'WorkerService should exist in the app');
assert.notEqual(workerEnd, -1, 'WorkerService should end before SessionService');
const failureStart = html.indexOf('function showWorkerFailure(');
const failureEnd = html.indexOf('\nfunction openQuickMenu(', failureStart);
assert.notEqual(failureStart, -1, 'showWorkerFailure should exist in the app');
assert.notEqual(failureEnd, -1, 'showWorkerFailure should end before openQuickMenu');
const source = html.slice(errorStart, errorEnd) + '\n' + html.slice(workerStart, workerEnd) + '\n' + html.slice(failureStart, failureEnd);
const runStart = html.indexOf('async function handleToolRun(id){');
const runEnd = html.indexOf('\nasync function syncSchedule(item){', runStart);
assert.notEqual(runStart, -1, 'handleToolRun should exist in the app');
assert.notEqual(runEnd, -1, 'handleToolRun should end before syncSchedule');
const handleToolRunSource = html.slice(runStart, runEnd);
const filterStart = html.indexOf('function filterContactsLocally(){');
const filterEnd = html.indexOf('\nasync function handleToolRun(id){', filterStart);
assert.notEqual(filterStart, -1, 'local number filter should exist in the app');
assert.notEqual(filterEnd, -1, 'local number filter should end before handleToolRun');
const filterSource = html.slice(filterStart, filterEnd);
const campaignStart = html.indexOf('class CampaignService{');
const campaignEnd = html.indexOf('\nfunction statusText(', campaignStart);
assert.notEqual(campaignStart, -1, 'CampaignService should exist in the app');
assert.notEqual(campaignEnd, -1, 'CampaignService should end before statusText');
const campaignSource = html.slice(campaignStart, campaignEnd);
const syncScheduleStart = html.indexOf('async function syncSchedule(item){');
const syncScheduleEnd = html.indexOf('\nasync function runScheduled(id){', syncScheduleStart);
assert.notEqual(syncScheduleStart, -1, 'syncSchedule should exist in the app');
assert.notEqual(syncScheduleEnd, -1, 'syncSchedule should end before runScheduled');
const syncScheduleSource = html.slice(syncScheduleStart, syncScheduleEnd);
const runScheduledStart = syncScheduleEnd + 1;
const runScheduledEnd = html.indexOf('\nasync function scheduleDuplicate(', runScheduledStart);
assert.notEqual(runScheduledEnd, -1, 'runScheduled should end before scheduleDuplicate');
const runScheduledSource = html.slice(runScheduledStart, runScheduledEnd);
const saved = new Map();
let responseStatus = 501;
let responseBody = { ok: false, error: 'Endpoint não implementado no worker' };
let networkFailure = null;
let workerConfig = { workerBaseUrl: 'http://127.0.0.1:3000', workerToken: '' };
let lastShownModal = null;
const requests = [];
const context = vm.createContext({
  window: {},
  DEFAULT_WORKER_URL: 'http://127.0.0.1:3000',
  WORKER_ERROR_KEY: 'was.worker.lastError',
  WORKER_STATUS_KEY: 'was.worker.status',
  ConfigService: { read: () => ({ ...workerConfig }) },
  esc: value => String(value ?? ''),
  showModal(options) { lastShownModal = options; },
  Storage: {
    read(key, fallback = null) { return saved.has(key) ? saved.get(key) : fallback; },
    write(key, value) { saved.set(key, value); return true; }
  },
  fetch: async (url, options) => {
    if (networkFailure) throw networkFailure;
    requests.push({ url: String(url), options });
    return {
      ok: responseStatus >= 200 && responseStatus < 300,
      status: responseStatus,
      async text() { return JSON.stringify(responseBody); }
    };
  },
  URL,
  AbortController,
  setTimeout,
  clearTimeout
});
vm.runInContext(source, context, { filename: 'index.html:worker-http' });
const WorkerService = vm.runInContext('WorkerService', context);
const getLastErrorText = vm.runInContext('lastWorkerErrorText', context);
const getWorkerAvailabilityLabel = vm.runInContext('workerAvailabilityLabel', context);
const showWorkerFailure = vm.runInContext('showWorkerFailure', context);

async function rejectedRequest(promise) {
  try { await promise; } catch (error) { return error; }
  assert.fail('expected the worker request to reject');
}

test('app keeps the exact 501 worker envelope, HTTP status, path and method for tool failures', async () => {
  const error = await rejectedRequest(WorkerService.runTool('e3'));
  assert.equal(error.status, 501);
  assert.equal(error.error, 'Endpoint não implementado no worker');
  assert.equal(error.message, 'Endpoint não implementado no worker');
  assert.equal(error.code, '');
  assert.equal(error.details, '');
  assert.equal(error.path, '/v1/tools/e3');
  assert.equal(error.method, 'POST');
  assert.equal(requests.at(-1).url, 'http://127.0.0.1:3000/v1/tools/e3');
  const stored = saved.get('was.worker.lastError');
  assert.equal(stored.status, 501);
  assert.equal(stored.error, 'Endpoint não implementado no worker');
  assert.equal(stored.details, '');
  assert.equal(saved.get('was.worker.status').state, 'online');
  assert.match(getLastErrorText(), /HTTP 501/);
  assert.match(getLastErrorText(), /Endpoint não implementado no worker/);
});

test('app applies the same HTTP diagnostics to session and send endpoints', async () => {
  responseStatus = 503;
  responseBody = { error: 'Session status failed', code: 'SESSION_STATUS_FAILED', details: 'upstream timeout' };
  const statusError = await rejectedRequest(WorkerService.sessionStatus());
  assert.equal(statusError.status, 503);
  assert.equal(statusError.error, 'Session status failed');
  assert.equal(statusError.details, 'upstream timeout');
  assert.equal(statusError.method, 'GET');
  assert.equal(saved.get('was.worker.status').state, 'offline');
  assert.equal(getWorkerAvailabilityLabel(), 'Worker offline (127.0.0.1:3000)');

  responseStatus = 409;
  responseBody = { ok: false, error: 'Pair the worker first', code: 'SESSION_NOT_CONNECTED', details: 'no local session' };
  const sendError = await rejectedRequest(WorkerService.sendMessage({ phone: '5511999999999', message: 'test' }));
  assert.equal(sendError.status, 409);
  assert.equal(sendError.error, 'Pair the worker first');
  assert.equal(sendError.code, 'SESSION_NOT_CONNECTED');
  assert.equal(sendError.details, 'no local session');
  assert.equal(sendError.path, '/send');
});

test('failed session-status network requests persist offline status and show a clear error', async () => {
  networkFailure = new TypeError('Failed to fetch');
  const error = await rejectedRequest(WorkerService.sessionStatus());
  networkFailure = null;
  assert.equal(error.status, null);
  assert.match(error.error, /Falha de rede ao acessar o worker/);
  assert.equal(saved.get('was.worker.status').state, 'offline');
  assert.equal(getWorkerAvailabilityLabel(), 'Worker offline (127.0.0.1:3000)');
  assert.equal(saved.get('was.worker.lastError').error, error.error);
  assert.match(getLastErrorText(), /Falha de rede ao acessar o worker/);

  showWorkerFailure(error, 'Falha ao testar conexão');
  assert.match(lastShownModal.body, /Worker offline \(127\.0\.0\.1:3000\)/);
  assert.match(lastShownModal.body, /Sem resposta HTTP - Falha de rede ao acessar o worker/);

  networkFailure = Object.assign(new Error('aborted'), { name: 'AbortError' });
  const timedOut = await rejectedRequest(WorkerService.sessionStatus());
  networkFailure = null;
  assert.match(timedOut.error, /Tempo esgotado ao aguardar o worker/);
  assert.equal(saved.get('was.worker.status').state, 'offline');
  showWorkerFailure(timedOut, 'Falha ao consultar GET /session/status');
  assert.match(lastShownModal.body, /Worker offline \(127\.0\.0\.1:3000\)/);
  assert.match(lastShownModal.body, /Sem resposta HTTP - Tempo esgotado ao aguardar o worker/);
});

test('worker tools honor local activation while the number filter stays local', async () => {
  let workerCalls = 0;
  let lastToast = '';
  let lastPayload = null;
  let lastModal = null;
  let lastDownload = null;
  let sheetClosed = false;
  const localCampaign = {
    items: [
      { id: 'one', number: '5511999999999', name: 'Ana' },
      { id: 'duplicate', number: '+55 11 99999-9999', name: 'Ana duplicada' },
      { id: 'invalid', number: 'sem telefone', name: 'Inválido' }
    ],
    selected: ['one', 'duplicate', 'invalid']
  };
  const toolContext = vm.createContext({
    TOOLS: [{ id: 'e2', name: 'Contact export', action: 'Export contacts' }, { id: 'a2', name: 'Number filter', detail: 'Filter numbers', action: 'Filter numbers' }],
    APP_NAME: 'Was a Sender Mobile',
    AppStore: { value: { activeTools: [] }, campaign: () => localCampaign, save() {} },
    WorkerService: { async runTool(id, payload) { workerCalls++; lastPayload = payload; return { contacts: [] }; } },
    formatPhone(raw) { const digits = String(raw || '').replace(/\D/g, ''); return /^\d{10,15}$/.test(digits) ? digits : ''; },
    showToast(message) { lastToast = message; },
    showModal(options) { lastModal = options; },
    closeSheet() { sheetClosed = true; },
    closeModal() {},
    renderCurrent() {},
    esc: value => String(value ?? ''),
    downloadToolCsv(...args) { lastDownload = args; },
    downloadContacts() {},
    Router: { go() {} }
  });
  vm.runInContext(filterSource + '\n' + handleToolRunSource, toolContext, { filename: 'index.html:local-tools' });
  const handleToolRun = vm.runInContext('handleToolRun', toolContext);
  await handleToolRun('e2');
  assert.equal(workerCalls, 0);
  assert.match(lastToast, /Ferramenta inativa/);
  assert.equal(sheetClosed, false);

  toolContext.AppStore.value.activeTools.push('e2');
  await handleToolRun('e2');
  assert.equal(workerCalls, 1);
  assert.equal(sheetClosed, true);
  sheetClosed = false;
  await handleToolRun('a2');
  assert.equal(workerCalls, 1);
  assert.equal(sheetClosed, true);
  assert.match(lastModal.body, /Filtro executado localmente: 1 válido\(s\) e 2 inválido\(s\)/);
  lastModal.actions[1].run();
  assert.equal(workerCalls, 1);
  assert.equal(lastDownload[0], 'filtro_numeros_local.csv');
  assert.equal(lastDownload[2].length, 3);
  lastModal.actions[0].run();
  assert.equal(localCampaign.items.length, 1);
  assert.deepEqual(localCampaign.selected, ['one']);
  assert.match(lastToast, /1 contato\(s\) válidos mantidos/);
  assert.match(html.slice(html.indexOf('function openToolSheet(id){'), html.indexOf('\nfunction renderAutomation(){')), /requiresActivation&&!active\?'disabled':''/);
  assert.match(html.slice(html.indexOf('case \'tool-toggle\''), html.indexOf('case \'tool-run\'')), /AppStore\.save\(\)/);
});

test('campaign review stays local and does not query session status', async () => {
  let sessionStatusCalls = 0;
  let campaignSendCalls = 0;
  let preview = null;
  const campaign = {
    items: [{ id: 'contact', number: '5511999999999', name: 'Ana', consent: true, variables: {} }],
    selected: ['contact'],
    messages: [{ text: 'Olá', poll: { question: '', options: [] } }],
    attachment: { type: 'image', name: '', mime: '', dataUrl: '', caption: '' },
    delays: { min: 8, max: 15, batch: 15, pause: 60 }
  };
  const campaignContext = vm.createContext({
    LicenseService: { read: () => ({ active: true }) },
    AppStore: { value: { accounts: [] }, campaign: () => campaign },
    APP_NAME: 'Was a Sender Mobile',
    WorkerService: {
      async sessionStatus() { sessionStatusCalls++; throw new Error('preview must not query the worker'); },
      async startCampaign() { campaignSendCalls++; return { job_id: 'job-1' }; }
    },
    showModal(options) { preview = options; },
    showToast() {},
    renderLicenseGate() { assert.fail('active license should allow campaign preview'); },
    esc: value => String(value ?? ''),
    statusText: value => String(value),
    $: () => null,
    Router: { go() {} }
  });
  vm.runInContext(campaignSource, campaignContext, { filename: 'index.html:campaign-preview' });
  const CampaignService = vm.runInContext('CampaignService', campaignContext);
  await CampaignService.start('chat');
  assert.equal(sessionStatusCalls, 0);
  assert.equal(campaignSendCalls, 0);
  assert.match(preview.body, /revisão e prévia locais/);
  assert.match(preview.body, /Nenhuma consulta ao worker acontece nesta prévia/);
  assert.equal(preview.actions[0].label, 'Enviar ao worker');
});

test('schedule creation does not require a local session; run errors come from the worker', async () => {
  let scheduleRequests = 0;
  let sendRequests = 0;
  let shownWorkerError = null;
  const item = { id: 'local-schedule', name: 'Local schedule', when: '2035-01-01T12:00:00.000Z', type: 'chat', campaign: {}, workerScheduleId: '' };
  const workerError = Object.assign(new Error('Pareie uma conta no worker.'), { status: 409, error: 'Pareie uma conta no worker.', code: 'SESSION_NOT_CONNECTED' });
  const scheduleContext = vm.createContext({
    LicenseService: { read: () => ({ active: true }) },
    AppStore: { value: { accounts: [], scheduled: [item] }, save() {} },
    WorkerService: {
      configured: true,
      async createSchedule() { scheduleRequests++; return { id: 'remote-schedule', status: 'scheduled' }; },
      async updateSchedule() { scheduleRequests++; return { id: 'remote-schedule', status: 'scheduled' }; },
      async runSchedule() { sendRequests++; throw workerError; },
      async startCampaign() { sendRequests++; throw workerError; }
    },
    CampaignService: { payload: () => ({ app: 'Was a Sender Mobile' }), async trackJob() {} },
    AppStoreCampaign: {},
    renderCurrent() {},
    showWorkerFailure(error, title) { shownWorkerError = { error, title }; },
    showToast() {}
  });
  vm.runInContext(syncScheduleSource + '\n' + runScheduledSource, scheduleContext, { filename: 'index.html:schedule-flow' });
  const syncSchedule = vm.runInContext('syncSchedule', scheduleContext);
  const runScheduled = vm.runInContext('runScheduled', scheduleContext);
  assert.equal(await syncSchedule(item), true);
  assert.equal(scheduleRequests, 1);
  assert.equal(item.workerScheduleId, 'remote-schedule');
  await runScheduled(item.id);
  assert.equal(sendRequests, 1);
  assert.equal(shownWorkerError.error.status, 409);
  assert.equal(shownWorkerError.error.error, 'Pareie uma conta no worker.');
});

test('app preserves native bridge worker error fields and HTTP status', async () => {
  context.window.WasWorkerBridge = {
    async request() {
      return { ok: false, status: 403, error: 'Group access denied', code: 'GROUP_NOT_JOINED', details: 'group_id=example@g.us' };
    }
  };
  const error = await rejectedRequest(WorkerService.runTool('e1', { group_id: 'example@g.us' }));
  assert.equal(error.status, 403);
  assert.equal(error.error, 'Group access denied');
  assert.equal(error.code, 'GROUP_NOT_JOINED');
  assert.equal(error.details, 'group_id=example@g.us');
  assert.equal(error.path, '/v1/tools/e1');
  assert.equal(error.method, 'POST');
});
