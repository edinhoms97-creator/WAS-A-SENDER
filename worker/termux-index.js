import express from 'express';
import cors from 'cors';
import makeWASocket, { DisconnectReason, useMultiFileAuthState } from '@whiskeysockets/baileys';
import pino from 'pino';
import { randomInt, randomUUID, timingSafeEqual } from 'node:crypto';
import fs from 'node:fs/promises';
import path from 'node:path';

const HOST = String(process.env.HOST || '127.0.0.1');
const PORT = Number(process.env.PORT || 3000);
const TOKEN = String(process.env.WORKER_TOKEN || '');
const ROOT = process.cwd();
const AUTH = path.join(ROOT, 'auth_info');
const SCHEDULES = path.join(ROOT, 'schedules.json');
const MAX_RECIPIENTS = 25;
const MAX_FILE = 15 * 1024 * 1024;
const app = express();
let socket, authState, starting, retryTimer, scheduleTimer, manual = false, pairing = false;
let state = 'disconnected', phone = '', user = null, latestJob = null, activeJob = null;
const jobs = new Map();
let schedules = [];

function privateHost(host) {
  const value = String(host || '').toLowerCase().replace(/^\[|\]$/g, '');
  if (['localhost', '::1'].includes(value) || value.endsWith('.localhost') || value.endsWith('.local')) return true;
  const octets = value.split('.').map(Number);
  if (octets.length !== 4 || octets.some(n => !Number.isInteger(n) || n < 0 || n > 255)) return false;
  const [a, b] = octets;
  return a === 10 || a === 127 || (a === 172 && b >= 16 && b <= 31) || (a === 192 && b === 168) || a === 169 && b === 254;
}
function loopbackOnly(host) {
  const value = String(host || '').toLowerCase().replace(/^\[|\]$/g, '');
  if (['localhost', '::1'].includes(value) || value.endsWith('.localhost')) return true;
  const octets = value.split('.').map(Number);
  return octets.length === 4 && octets[0] === 127 && octets.every(n => Number.isInteger(n) && n >= 0 && n <= 255);
}
function corsOrigin(origin, callback) {
  if (!origin) return callback(null, true);
  if (String(process.env.ALLOWED_ORIGINS || '').split(',').map(s => s.trim()).includes(origin)) return callback(null, true);
  if (origin === 'capacitor://localhost' || origin === 'ionic://localhost') return callback(null, true);
  try { return callback(null, ['http:', 'https:'].includes(new URL(origin).protocol) && privateHost(new URL(origin).hostname)); }
  catch { return callback(null, false); }
}
app.disable('x-powered-by');
app.use(cors({ origin: corsOrigin, methods: ['GET', 'POST', 'PUT', 'OPTIONS'], allowedHeaders: ['Accept', 'Authorization', 'Content-Type'], maxAge: 600 }));
app.use(express.json({ limit: '22mb', strict: true }));
app.use((req, res, next) => {
  if (req.path === '/healthz' || !TOKEN) return next();
  const got = Buffer.from(String(req.get('authorization') || '').replace(/^Bearer\s+/i, ''));
  const want = Buffer.from(TOKEN);
  if (!got.length || got.length !== want.length || !timingSafeEqual(got, want)) return res.status(401).json({ error: 'Token do worker inválido ou ausente.' });
  next();
});
function error(res, e, status = 400) { return res.status(status).json({ error: String(e?.message || 'Solicitação inválida.') }); }
function phoneStatus() {
  const jid = String(user?.id || socket?.user?.id || '');
  const fromSession = jid ? jid.split(':')[0].split('@')[0] : '';
  return { status: state, session_id: 'local', phone: fromSession || phone || null, name: user?.name || user?.notify || null };
}
function numericCode(value) {
  const code = String(value || '').replace(/-/g, '');
  if (!/^\d{8}$/.test(code)) throw new Error('O WhatsApp não retornou código numérico de 8 dígitos.');
  return `${code.slice(0, 4)}-${code.slice(4)}`;
}
function wait(ms) { return new Promise(resolve => setTimeout(resolve, ms)); }
function timed(promise, ms, message) {
  let timer;
  return Promise.race([promise, new Promise((_, reject) => { timer = setTimeout(() => reject(new Error(message)), ms); })]).finally(() => clearTimeout(timer));
}
async function ensureSocket() {
  if (socket && state !== 'disconnected') return socket;
  if (starting) return starting;
  manual = false;
  starting = (async () => {
    await fs.mkdir(AUTH, { recursive: true, mode: 0o700 });
    try { await fs.chmod(AUTH, 0o700); } catch {}
    const auth = await useMultiFileAuthState(AUTH);
    authState = auth.state;
    const client = makeWASocket({ auth: auth.state, logger: pino({ level: 'silent' }), printQRInTerminal: false, syncFullHistory: false, markOnlineOnConnect: false });
    socket = client;
    if (auth.state.creds.registered) state = 'connecting';
    client.ev.on('creds.update', auth.saveCreds);
    client.ev.on('connection.update', update => {
      if (client !== socket) return;
      if (update.connection === 'connecting') state = 'connecting';
      if (update.connection === 'open') { state = 'connected'; user = client.user || null; phone = ''; retryTimer = null; }
      if (update.connection !== 'close') return;
      const code = Number(update.lastDisconnect?.error?.output?.statusCode || 0);
      socket = null; user = null;
      if (manual || code === DisconnectReason.loggedOut || code === DisconnectReason.connectionReplaced) {
        state = 'disconnected';
        if (code === DisconnectReason.loggedOut) { authState = null; void fs.rm(AUTH, { recursive: true, force: true }); }
      } else {
        state = 'reconnecting';
        if (!retryTimer) retryTimer = setTimeout(() => { retryTimer = null; void ensureSocket().catch(() => { state = 'reconnecting'; }); }, 2500);
      }
    });
    return client;
  })().finally(() => { starting = null; });
  return starting;
}
async function groups() {
  if (!socket || state !== 'connected') throw Object.assign(new Error('Pareie uma conta antes de extrair grupos.'), { status: 409 });
  const values = await socket.groupFetchAllParticipating();
  return Object.entries(values || {}).map(([id, g]) => ({ id, name: String(g.subject || g.name || id), participants_count: g.participants?.length || 0, can_send: true })).sort((a, b) => a.name.localeCompare(b.name));
}
function localDateParts() {
  const now = new Date();
  const hour = Number(new Intl.DateTimeFormat('en-US', { timeZone: 'America/Sao_Paulo', hour: '2-digit', hour12: false }).format(now));
  return { data: new Intl.DateTimeFormat('pt-BR', { timeZone: 'America/Sao_Paulo' }).format(now), hora: new Intl.DateTimeFormat('pt-BR', { timeZone: 'America/Sao_Paulo', hour: '2-digit', minute: '2-digit', hour12: false }).format(now), saudacao: hour < 12 ? 'Bom dia' : hour < 18 ? 'Boa tarde' : 'Boa noite' };
}
function template(text, recipient) {
  const parts = localDateParts();
  const values = { nome: recipient.name || '', numero: recipient.number || recipient.groupId || '', grupo: recipient.name || '', ...parts, random_num: String(randomInt(1000, 10000)) };
  return String(text || '').replace(/\{(nome|numero|grupo|data|hora|saudacao|random_num)\}/gi, (_m, key) => values[key.toLowerCase()] ?? '');
}
function cleanPoll(poll) {
  if (!poll || typeof poll !== 'object') return null;
  const question = String(poll.question || '').trim().slice(0, 180);
  const options = Array.isArray(poll.options) ? poll.options.map(v => String(v?.text ?? v ?? '').trim()).filter(Boolean).slice(0, 12) : [];
  if (!question && !options.length) return null;
  if (!question || options.length < 2) throw new Error('Enquete precisa de pergunta e duas opções.');
  return { question, options };
}
function prepare(body) {
  if (body?.consent_confirmed !== true) throw new Error('Confirme a autorização antes de enviar.');
  const mode = body.mode;
  if (!['chat', 'groups'].includes(mode)) throw new Error('Modo inválido.');
  if (!Array.isArray(body.recipients) || !body.recipients.length || body.recipients.length > MAX_RECIPIENTS) throw new Error(`Selecione de 1 a ${MAX_RECIPIENTS} destinatários.`);
  const recipients = body.recipients.map((item, i) => {
    if (mode === 'chat') {
      const number = String(item.number || '').replace(/\D/g, '');
      if (!/^\d{10,15}$/.test(number) || item.consent !== true) throw new Error(`Telefone ou opt-in inválido no contato ${i + 1}.`);
      return { jid: `${number}@s.whatsapp.net`, number, name: String(item.name || '').slice(0, 80) };
    }
    const groupId = String(item.group_id || '');
    if (!/^\d{5,30}(?:-[\d-]+)?@g\.us$/.test(groupId) || item.can_send !== true) throw new Error(`Grupo ou autorização inválido no item ${i + 1}.`);
    return { jid: groupId, groupId, name: String(item.name || '').slice(0, 100) };
  });
  let messages = Array.isArray(body.messages) ? body.messages.slice(0, 5).map(m => ({ text: String(m?.text || '').slice(0, 3000), poll: cleanPoll(m?.poll) })).filter(m => m.text.trim() || m.poll) : [];
  let attachment = null;
  if (body.attachment?.data_url) {
    const match = String(body.attachment.data_url).match(/^data:([^;,]+)?;base64,([A-Za-z0-9+/=\r\n]+)$/);
    if (!match) throw new Error('Anexo inválido.');
    const bytes = Buffer.from(match[2].replace(/\s/g, ''), 'base64');
    if (!bytes.length || bytes.length > MAX_FILE) throw new Error('Anexo maior que 15 MB.');
    attachment = { bytes, mime: String(match[1] || body.attachment.mime || 'application/octet-stream'), type: String(body.attachment.type || 'doc'), name: path.basename(String(body.attachment.name || 'anexo')).slice(0, 120), caption: String(body.attachment.caption || '').slice(0, 1024) };
  }
  if (!messages.length && attachment) messages = [{ text: '', poll: null }];
  if (!messages.length) throw new Error('Inclua uma mensagem, enquete válida ou anexo.');
  const d = body.delays || {}, min = Math.min(3600, Math.max(8, Number(d.min) || 8)), max = Math.min(3600, Math.max(8, Number(d.max) || 15));
  return { mode, recipients, messages, attachment, name: String(body.name || '').slice(0, 80), delays: { min: Math.min(min, max), max: Math.max(min, max), batch: Math.min(20, Math.max(1, Number(d.batch) || 15)), pause: Math.min(86400, Math.max(60, Number(d.pause) || 60)) }, scheduled_at: body.scheduled_at || null };
}
function publicJob(job) {
  return job ? { job_id: job.id, status: job.status, sent: job.sent, failed: job.failed, total: job.total, progress: job.total ? Math.round((job.sent + job.failed) * 100 / job.total) : 0, message: job.message } : { status: 'idle', sent: 0, failed: 0, total: 0, progress: 0 };
}
async function waitReady(job, ms = 0) {
  let remaining = ms;
  while (!job.stop && (job.pause || remaining > 0)) {
    job.status = job.pause ? 'paused' : 'running';
    const slice = Math.min(250, remaining || 250);
    await wait(slice);
    remaining = Math.max(0, remaining - slice);
  }
  if (!job.stop) job.status = 'running';
}
function mediaContent(file, caption) {
  if (!file) return null;
  const note = String(caption || file.caption || '').slice(0, 1024);
  if (file.type === 'audio' || file.mime.startsWith('audio/')) return { audio: file.bytes, mimetype: file.mime, ptt: false };
  if (file.type === 'image' && file.mime.startsWith('image/')) return { image: file.bytes, mimetype: file.mime, caption: note };
  if (file.mime.startsWith('video/')) return { video: file.bytes, mimetype: file.mime, caption: note };
  return { document: file.bytes, mimetype: file.mime, fileName: file.name, caption: note };
}
async function runJob(job, data) {
  if (activeJob && ['queued', 'running', 'paused'].includes(activeJob.status)) { job.status = 'failed'; job.message = 'Outra campanha está em andamento.'; return; }
  activeJob = job; job.status = 'running';
  try {
    if (!socket || state !== 'connected') throw new Error('Sessão WhatsApp desconectada.');
    if (data.mode === 'groups') {
      const joined = new Set(Object.keys(await socket.groupFetchAllParticipating() || {}));
      if (data.recipients.some(r => !joined.has(r.groupId))) throw new Error('A sessão não pertence a todos os grupos selecionados.');
    }
    for (let i = 0; i < data.recipients.length; i++) {
      await waitReady(job); if (job.stop) break;
      if (i) { await waitReady(job, randomInt(data.delays.min, data.delays.max + 1) * 1000); if (job.stop) break; }
      const recipient = data.recipients[i], message = data.messages[i % data.messages.length], text = template(message.text, recipient);
      try {
        const media = mediaContent(data.attachment, text || data.attachment?.caption);
        if (media) await socket.sendMessage(recipient.jid, media);
        else if (text.trim()) await socket.sendMessage(recipient.jid, { text });
        if (message.poll) { if (media || text.trim()) await wait(1000); await socket.sendMessage(recipient.jid, { poll: { name: template(message.poll.question, recipient), values: message.poll.options, selectableCount: 1 } }); }
        job.sent++;
      } catch { job.failed++; }
      if ((i + 1) % data.delays.batch === 0 && i + 1 < data.recipients.length && !job.stop) await waitReady(job, data.delays.pause * 1000);
    }
    job.status = job.stop ? 'stopped' : job.failed ? 'completed_with_errors' : 'completed';
    job.message = job.stop ? 'Campanha interrompida.' : job.failed ? 'Campanha concluída com falhas.' : 'Campanha concluída.';
  } catch (e) { job.status = 'failed'; job.message = String(e.message || 'Falha no envio.').slice(0, 180); }
  finally { activeJob = activeJob?.id === job.id ? null : activeJob; job.updated_at = new Date().toISOString(); }
}
function createJob(payload) {
  if (!socket || state !== 'connected') throw Object.assign(new Error('Pareie uma conta antes de enviar.'), { status: 409 });
  const data = prepare(payload);
  if (activeJob && ['queued', 'running', 'paused'].includes(activeJob.status)) throw Object.assign(new Error('Aguarde ou pare a campanha atual.'), { status: 409 });
  const job = { id: randomUUID(), status: 'queued', sent: 0, failed: 0, total: data.recipients.length, message: 'Campanha na fila.', stop: false, pause: false };
  jobs.set(job.id, job); latestJob = job;
  setImmediate(() => void runJob(job, data));
  return job;
}
async function saveSchedules() { const temp = `${SCHEDULES}.tmp`; await fs.writeFile(temp, JSON.stringify(schedules, null, 2), { mode: 0o600 }); await fs.rename(temp, SCHEDULES); }
function schedulePublic(item) { return { id: item.id, schedule_id: item.id, name: item.name, status: item.status, scheduled_at: item.scheduled_at, job_id: item.job_id || null, error: item.error || null }; }
async function scheduleTick() {
  for (const item of schedules) {
    if (!['scheduled', 'waiting_connection'].includes(item.status) || Date.parse(item.scheduled_at) > Date.now()) continue;
    try { const job = createJob(item.payload); item.job_id = job.id; item.status = 'running'; item.error = null; }
    catch (e) { item.status = e.status === 409 ? 'waiting_connection' : 'failed'; item.error = String(e.message || 'Falha no agendamento.'); }
    await saveSchedules();
  }
  for (const item of schedules) {
    const job = jobs.get(item.job_id);
    if (item.status === 'running' && job && ['completed', 'completed_with_errors', 'stopped', 'failed'].includes(job.status)) { item.status = job.status; await saveSchedules(); }
  }
}
app.get('/healthz', (_req, res) => res.json({ ok: true, service: 'was-a-sender-worker', version: 'termux-1.0' }));
app.get(['/session/status', '/v1/session/status', '/v1/sessions/:id'], (_req, res) => res.json(phoneStatus()));
app.post(['/pair-code', '/v1/sessions/pairing-code'], async (req, res) => {
  try {
    const digits = String(req.body?.phone || '').replace(/\D/g, '');
    if (!/^\d{10,15}$/.test(digits)) return error(res, new Error('Informe o telefone com DDI e apenas dígitos.'));
    if (state === 'connected' || authState?.creds?.registered) return error(res, new Error('Já há uma conta WhatsApp vinculada.'), 409);
    if (pairing) return error(res, new Error('Uma solicitação de pareamento já está em andamento.'), 409);
    pairing = true; phone = digits; state = 'connecting';
    const client = await ensureSocket();
    await timed(client.waitForSocketOpen(), 25000, 'Tempo esgotado ao conectar ao WhatsApp.');
    const code = numericCode(await client.requestPairingCode(digits, String(randomInt(10_000_000, 100_000_000))));
    state = 'awaiting_code';
    res.status(202).json({ code, status: state, phone: digits, session_id: 'local', expires_in: 60 });
  } catch (e) { state = socket ? 'connecting' : 'disconnected'; error(res, e, e.status || 502); }
  finally { pairing = false; }
});
app.post(['/session/disconnect', '/v1/sessions/:id/disconnect'], async (_req, res) => {
  manual = true; clearTimeout(retryTimer); retryTimer = null; const old = socket; socket = null; user = null; phone = ''; state = 'disconnected';
  if (activeJob) { activeJob.stop = true; activeJob.pause = false; }
  try { await old?.logout(); } catch { try { await old?.end(new Error('Sessão encerrada.')); } catch {} }
  await fs.rm(AUTH, { recursive: true, force: true }); authState = null; res.json(phoneStatus());
});
app.post('/v1/sessions/:id/confirm', (_req, res) => res.status(state === 'connected' ? 200 : 202).json(phoneStatus()));
app.get(['/groups', '/v1/groups'], async (_req, res) => { try { res.json({ groups: await groups() }); } catch (e) { error(res, e, e.status || 500); } });
app.post('/v1/groups/extract', async (_req, res) => { try { res.json({ groups: await groups() }); } catch (e) { error(res, e, e.status || 500); } });
app.post(['/campaigns/start', '/v1/campaigns'], (req, res) => { try { const job = createJob(req.body); res.status(202).json({ job_id: job.id, id: job.id, status: job.status }); } catch (e) { error(res, e, e.status || 400); } });
app.get(['/campaigns/status', '/v1/campaigns/status'], (_req, res) => res.json(publicJob(latestJob)));
app.get('/v1/campaigns/:id', (req, res) => { const job = jobs.get(req.params.id); return job ? res.json(publicJob(job)) : error(res, new Error('Campanha não encontrada.'), 404); });
app.post(['/campaigns/pause', '/v1/campaigns/pause'], (req, res) => {
  const job = jobs.get(String(req.body?.job_id || activeJob?.id || ''));
  if (!job || !['queued', 'running', 'paused'].includes(job.status)) return error(res, new Error('Não há campanha ativa para pausar.'), 404);
  job.pause = req.body?.action === 'resume' ? false : req.body?.action === 'pause' ? true : !job.pause;
  job.status = job.pause ? 'paused' : 'running'; res.json(publicJob(job));
});
app.post(['/campaigns/stop', '/v1/campaigns/stop'], (req, res) => {
  const job = jobs.get(String(req.body?.job_id || activeJob?.id || ''));
  if (!job || !['queued', 'running', 'paused'].includes(job.status)) return error(res, new Error('Não há campanha ativa para interromper.'), 404);
  job.stop = true; job.pause = false; res.json(publicJob(job));
});
app.get('/v1/schedules', (_req, res) => res.json({ schedules: schedules.map(schedulePublic) }));
app.post('/v1/schedules', async (req, res) => {
  try { const payload = { ...req.body },time = Date.parse(payload.scheduled_at || ''); if (!Number.isFinite(time) || time <= Date.now()) throw new Error('Escolha uma data futura.'); prepare(payload); const item = { id: randomUUID(), name: String(payload.name || 'Campanha agendada').slice(0, 80), scheduled_at: new Date(time).toISOString(), status: 'scheduled', payload }; schedules.push(item); await saveSchedules(); res.status(201).json(schedulePublic(item)); }
  catch (e) { error(res, e, e.status || 400); }
});
app.put('/v1/schedules/:id', async (req, res) => {
  try { const item = schedules.find(value => value.id === req.params.id); if (!item) return error(res, new Error('Agendamento não encontrado.'), 404); const payload = { ...req.body },time = Date.parse(payload.scheduled_at || ''); if (!Number.isFinite(time) || time <= Date.now()) throw new Error('Escolha uma data futura.'); prepare(payload); Object.assign(item, { name: String(payload.name || item.name).slice(0, 80), scheduled_at: new Date(time).toISOString(), status: 'scheduled', payload, job_id: null, error: null }); await saveSchedules(); res.json(schedulePublic(item)); }
  catch (e) { error(res, e, e.status || 400); }
});
app.post('/v1/schedules/:id/run', async (req, res) => {
  try { const item = schedules.find(value => value.id === req.params.id); if (!item) return error(res, new Error('Agendamento não encontrado.'), 404); const job = createJob(item.payload); item.job_id = job.id; item.status = 'running'; await saveSchedules(); res.status(202).json({ ...schedulePublic(item), job_id: job.id }); }
  catch (e) { error(res, e, e.status || 400); }
});
const toolIds = new Set(['e1','e2','e3','e4','e5','g1','g2','g3','g4','g5','a1','a2','a3','a4','a5','l1','l2','l3','l4','l5']);
app.post('/v1/tools/:id', async (req, res) => {
  if (!toolIds.has(req.params.id)) return error(res, new Error('Ferramenta desconhecida.'), 404);
  if (req.params.id === 'e1') { try { return res.json({ groups: await groups(), message: 'Grupos da sessão conectada.' }); } catch (e) { return error(res, e, e.status || 500); } }
  return error(res, new Error('Esta ferramenta precisa de uma integração autorizada adicional; o worker não simula scraping nem ingresso em grupos.'), 501);
});
app.use((e, _req, res, _next) => error(res, e, e.status || (e.type === 'entity.too.large' ? 413 : 500)));

async function start() {
  if (!Number.isInteger(PORT) || PORT < 1 || PORT > 65535) throw new Error('PORT inválida.');
  if (!loopbackOnly(HOST) && !TOKEN) throw new Error('Defina WORKER_TOKEN antes de expor o worker na rede local.');
  await fs.mkdir(AUTH, { recursive: true, mode: 0o700 });
  try { schedules = JSON.parse(await fs.readFile(SCHEDULES, 'utf8')); if (!Array.isArray(schedules)) schedules = []; } catch { schedules = []; }
  const server = app.listen(PORT, HOST, () => console.log(`Was a Sender Worker (Termux) em http://${HOST}:${PORT}`));
  scheduleTimer = setInterval(() => { void scheduleTick(); }, 5000); scheduleTimer.unref?.();
  try { await fs.access(path.join(AUTH, 'creds.json')); void ensureSocket().catch(() => { state = 'reconnecting'; }); } catch {}
  const stop = async () => { manual = true; clearInterval(scheduleTimer); clearTimeout(retryTimer); if (activeJob) activeJob.stop = true; try { await socket?.end(new Error('Worker encerrado.')); } catch {} server.close(() => process.exit(0)); };
  process.once('SIGINT', stop); process.once('SIGTERM', stop);
}
start().catch(e => { console.error(String(e.message || e)); process.exitCode = 1; });
