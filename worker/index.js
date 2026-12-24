import express from 'express';
import cors from 'cors';
import makeWASocket, { DisconnectReason, useMultiFileAuthState } from '@whiskeysockets/baileys';
import pino from 'pino';
import { randomInt, randomUUID, timingSafeEqual } from 'node:crypto';
import fs from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const HOST = String(process.env.HOST || '127.0.0.1').trim();
const PORT = Number.parseInt(process.env.PORT || '3000', 10);
const WORKER_TOKEN = String(process.env.WORKER_TOKEN || '');
const AUTH_DIR = path.join(HERE, 'auth_info');
const SCHEDULES_FILE = path.join(HERE, 'schedules.json');
const MAX_RECIPIENTS = 25;
const MAX_ATTACHMENT_BYTES = 15 * 1024 * 1024;
const MAX_MESSAGE_LENGTH = 3000;
const app = express();

let socket = null;
let authState = null;
let socketStartPromise = null;
let pairingPromise = null;
let reconnectTimer = null;
let schedulerTimer = null;
let server = null;
let manualDisconnect = false;
let pairingRequested = false;
let connectionState = 'disconnected';
let requestedPhone = '';
let currentUser = null;
let reconnectAttempt = 0;
let activeJob = null;
let latestJob = null;
const jobs = new Map();
const contactsCache = new Map();
const chatsCache = new Map();
let schedules = [];
let schedulesLoaded = false;

class HttpError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

function isPrivateIpv4(host) {
  const octets = String(host || '').split('.').map(Number);
  if (octets.length !== 4 || octets.some(value => !Number.isInteger(value) || value < 0 || value > 255)) return false;
  const [a, b] = octets;
  return a === 10 || a === 127 || (a === 172 && b >= 16 && b <= 31) || (a === 192 && b === 168) || (a === 169 && b === 254);
}

function isLoopbackHost(host) {
  const value = String(host || '').toLowerCase().replace(/^\[|\]$/g, '');
  return value === 'localhost' || value === '::1' || value.startsWith('127.') || value.endsWith('.localhost') || value.endsWith('.local') || isPrivateIpv4(value);
}

function isLoopbackOnlyHost(host) {
  const value = String(host || '').toLowerCase().replace(/^\[|\]$/g, '');
  if (value === 'localhost' || value === '::1' || value.endsWith('.localhost')) return true;
  const octets = value.split('.').map(Number);
  return octets.length === 4 && octets[0] === 127 && octets.every(part => Number.isInteger(part) && part >= 0 && part <= 255);
}

function allowOrigin(origin) {
  if (!origin) return true;
  const configured = String(process.env.ALLOWED_ORIGINS || '').split(',').map(value => value.trim()).filter(Boolean);
  if (configured.includes(origin)) return true;
  if (['capacitor://localhost', 'ionic://localhost', 'http://localhost', 'http://127.0.0.1'].includes(origin)) return true;
  try {
    const parsed = new URL(origin);
    return ['http:', 'https:'].includes(parsed.protocol) && isLoopbackHost(parsed.hostname);
  } catch {
    return false;
  }
}

app.disable('x-powered-by');
app.use(cors({
  origin(origin, callback) {
    if (allowOrigin(origin)) return callback(null, true);
    return callback(new HttpError(403, 'Origem não permitida pelo worker local.'));
  },
  methods: ['GET', 'POST', 'PUT', 'OPTIONS'],
  allowedHeaders: ['Accept', 'Authorization', 'Content-Type'],
  maxAge: 600
}));
app.use(express.json({ limit: '22mb', strict: true }));
app.use((req, res, next) => {
  if (req.path === '/healthz' || !WORKER_TOKEN) return next();
  const provided = String(req.get('authorization') || '').replace(/^Bearer\s+/i, '');
  const expectedBytes = Buffer.from(WORKER_TOKEN);
  const providedBytes = Buffer.from(provided);
  if (!provided || expectedBytes.length !== providedBytes.length || !timingSafeEqual(expectedBytes, providedBytes)) {
    return res.status(401).json(req.path === '/send' ? { ok: false, error: 'Token do worker inválido ou ausente.' } : { error: 'Token do worker inválido ou ausente.' });
  }
  return next();
});

function asyncRoute(handler) {
  return (req, res, next) => Promise.resolve(handler(req, res, next)).catch(next);
}

function normalizePhone(value) {
  if (typeof value !== 'string' || !/^\d{10,15}$/.test(value)) {
    throw new HttpError(400, 'Informe o telefone apenas com dígitos, incluindo DDI (10 a 15 dígitos).');
  }
  return value;
}

function formatPairCode(value) {
  const code = String(value || '').replace(/[-\s]/g, '').toUpperCase();
  if (!/^[A-Z0-9]{8}$/.test(code)) throw new HttpError(502, 'O WhatsApp não retornou um código de pareamento alfanumérico válido de 8 caracteres.');
  return `${code.slice(0, 4)}-${code.slice(4)}`;
}

function sessionStatus() {
  const userId = String(currentUser?.id || socket?.user?.id || '');
  const phoneFromAccount = userId ? userId.split(':')[0].split('@')[0] : '';
  return {
    status: connectionState,
    session_id: 'local',
    phone: phoneFromAccount || requestedPhone || null,
    name: currentUser?.name || currentUser?.notify || socket?.user?.name || socket?.user?.notify || null
  };
}

function requireConnected() {
  if (!socket || connectionState !== 'connected') throw new HttpError(409, 'Pareie uma conta WhatsApp antes de usar esta função.');
  return socket;
}

function withTimeout(promise, milliseconds, message) {
  let timer;
  return Promise.race([
    promise,
    new Promise((_, reject) => { timer = setTimeout(() => reject(new HttpError(504, message)), milliseconds); })
  ]).finally(() => clearTimeout(timer));
}

async function ensureSocket() {
  if (socket && connectionState !== 'disconnected') return socket;
  if (socketStartPromise) return socketStartPromise;
  manualDisconnect = false;
  socketStartPromise = (async () => {
    await fs.mkdir(AUTH_DIR, { recursive: true, mode: 0o700 });
    try { await fs.chmod(AUTH_DIR, 0o700); } catch { /* best effort on filesystems without POSIX modes */ }
    const auth = await useMultiFileAuthState(AUTH_DIR);
    authState = auth.state;
    const client = makeWASocket({
      auth: auth.state,
      logger: pino({ level: 'silent' }),
      printQRInTerminal: false,
      syncFullHistory: false,
      markOnlineOnConnect: false,
      connectTimeoutMs: 30_000,
      defaultQueryTimeoutMs: 30_000
    });
    socket = client;
    if (auth.state.creds.registered) connectionState = 'connecting';
    client.ev.on('creds.update', auth.saveCreds);
    client.ev.on('connection.update', update => onConnectionUpdate(client, update));
    client.ev.on('contacts.upsert', records => cacheContacts(records));
    client.ev.on('contacts.update', records => cacheContacts(records));
    client.ev.on('chats.upsert', records => cacheChats(records));
    client.ev.on('messaging-history.set', event => {
      cacheContacts(event?.contacts || []);
      cacheChats(event?.chats || []);
    });
    return client;
  })().finally(() => { socketStartPromise = null; });
  return socketStartPromise;
}

function cacheContacts(records) {
  if (!Array.isArray(records)) return;
  for (const record of records) {
    const id = String(record?.id || '');
    if (!id || id.endsWith('@g.us') || id.endsWith('@broadcast')) continue;
    contactsCache.set(id, {
      number: id.split(':')[0].split('@')[0],
      name: String(record.name || record.notify || record.verifiedName || '')
    });
  }
}

function cacheChats(records) {
  if (!Array.isArray(records)) return;
  for (const record of records) {
    const id = String(record?.id || '');
    if (!id) continue;
    chatsCache.set(id, {
      id,
      name: String(record.name || record.subject || record.id),
      unread_count: Math.max(0, Number(record.unreadCount || 0))
    });
  }
}

function scheduleReconnect() {
  if (manualDisconnect || reconnectTimer) return;
  const delay = Math.min(30_000, 1_500 * (2 ** Math.min(reconnectAttempt++, 5)));
  reconnectTimer = setTimeout(() => {
    reconnectTimer = null;
    if (!manualDisconnect) ensureSocket().catch(() => { connectionState = 'connecting'; scheduleReconnect(); });
  }, delay);
  reconnectTimer.unref?.();
}

function onConnectionUpdate(client, update) {
  if (client !== socket && connectionState !== 'disconnected') return;
  if (update.connection === 'connecting') {
    connectionState = pairingRequested ? 'awaiting_code' : 'connecting';
  }
  if (update.connection === 'open') {
    reconnectAttempt = 0;
    pairingRequested = false;
    connectionState = 'connected';
    currentUser = client.user || null;
    requestedPhone = '';
    return;
  }
  if (update.connection !== 'close') return;

  const error = update.lastDisconnect?.error;
  const statusCode = Number(error?.output?.statusCode || error?.data?.statusCode || 0);
  const permanent = statusCode === DisconnectReason.loggedOut || statusCode === DisconnectReason.connectionReplaced;
  if (client === socket) socket = null;
  currentUser = null;
  pairingRequested = false;
  if (manualDisconnect || permanent) {
    connectionState = 'disconnected';
    if (statusCode === DisconnectReason.loggedOut) {
      authState = null;
      fs.rm(AUTH_DIR, { recursive: true, force: true }).catch(() => {});
    }
    return;
  }
  connectionState = 'connecting';
  scheduleReconnect();
}

function getGroups() {
  const client = requireConnected();
  return client.groupFetchAllParticipating().then(records => Object.entries(records || {}).map(([id, group]) => ({
    id,
    name: String(group.subject || group.name || id),
    participants_count: Array.isArray(group.participants) ? group.participants.length : 0,
    can_send: true
  })).sort((a, b) => a.name.localeCompare(b.name)));
}

function cleanPoll(poll) {
  if (!poll || typeof poll !== 'object') return null;
  const question = String(poll.question || poll.name || '').trim().slice(0, 180);
  const options = Array.isArray(poll.options) ? poll.options.map(value => String(value?.text ?? value ?? '').trim()).filter(Boolean).slice(0, 12) : [];
  if (!question && options.length === 0) return null;
  if (!question || options.length < 2) throw new HttpError(400, 'Uma enquete precisa de uma pergunta e pelo menos duas opções.');
  return { question, options };
}

function cleanAttachment(attachment) {
  if (!attachment || typeof attachment !== 'object' || !attachment.data_url) return null;
  const dataUrl = String(attachment.data_url);
  const match = dataUrl.match(/^data:([^;,]+)?;base64,([A-Za-z0-9+/=\r\n]+)$/);
  if (!match) throw new HttpError(400, 'Anexo inválido; envie um arquivo de até 15 MB.');
  const buffer = Buffer.from(match[2].replace(/\s/g, ''), 'base64');
  if (!buffer.length || buffer.length > MAX_ATTACHMENT_BYTES) throw new HttpError(413, 'O anexo precisa ter até 15 MB.');
  const mime = String(match[1] || attachment.mime || 'application/octet-stream').toLowerCase();
  const type = String(attachment.type || 'image');
  if (!['image', 'doc', 'audio'].includes(type)) throw new HttpError(400, 'Tipo de anexo não suportado.');
  return {
    buffer,
    mime,
    type,
    name: path.basename(String(attachment.name || 'anexo')).replace(/[\r\n]/g, '').slice(0, 120) || 'anexo',
    caption: String(attachment.caption || '').slice(0, 1024)
  };
}

function cleanVariables(value) {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return {};
  const result = {};
  for (const [rawKey, rawValue] of Object.entries(value).slice(0, 30)) {
    const key = String(rawKey).normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase().replace(/[^a-z0-9_]/g, '_').replace(/^_+|_+$/g, '').slice(0, 40);
    if (key && typeof rawValue !== 'object') result[key] = String(rawValue ?? '').slice(0, 200);
  }
  return result;
}

function prepareCampaign(payload) {
  if (!payload || typeof payload !== 'object') throw new HttpError(400, 'Corpo da campanha inválido.');
  const mode = payload.mode === 'groups' ? 'groups' : payload.mode === 'chat' ? 'chat' : '';
  if (!mode) throw new HttpError(400, 'Modo da campanha inválido.');
  if (!Array.isArray(payload.recipients) || payload.recipients.length === 0) throw new HttpError(400, 'Selecione ao menos um destinatário.');
  if (payload.recipients.length > MAX_RECIPIENTS) throw new HttpError(413, `O limite deste worker local é ${MAX_RECIPIENTS} destinatários por campanha.`);
  const recipients = payload.recipients.map((item, index) => {
    if (!item || typeof item !== 'object') throw new HttpError(400, `Destinatário ${index + 1} inválido.`);
    if (mode === 'chat') {
      const number = String(item.number || '').replace(/\D/g, '');
      if (!/^\d{10,15}$/.test(number)) throw new HttpError(400, `Telefone inválido no destinatário ${index + 1}.`);
      if (item.consent !== true) throw new HttpError(403, `O destinatário ${index + 1} não tem opt-in confirmado.`);
      return { jid: `${number}@s.whatsapp.net`, number, name: String(item.name || '').slice(0, 80), groupId: '', variables: cleanVariables(item.variables) };
    }
    const groupId = String(item.group_id || '');
    if (!/^\d{5,30}(?:-[\d-]+)?@g\.us$/.test(groupId)) throw new HttpError(400, `ID de grupo inválido no destinatário ${index + 1}.`);
    if (item.can_send !== true) throw new HttpError(403, `A autorização para o grupo ${index + 1} não foi confirmada.`);
    return { jid: groupId, number: '', name: String(item.name || '').slice(0, 100), groupId };
  });
  let messages = Array.isArray(payload.messages) ? payload.messages.slice(0, 5).map(message => ({
    text: String(message?.text || '').slice(0, MAX_MESSAGE_LENGTH),
    poll: cleanPoll(message?.poll)
  })).filter(message => message.text.trim() || message.poll) : [];
  const attachment = cleanAttachment(payload.attachment);
  if (!messages.length && attachment) messages = [{ text: '', poll: null }];
  if (!messages.length) throw new HttpError(400, 'Escreva pelo menos uma mensagem, enquete ou anexe um arquivo.');
  const delays = payload.delays || {};
  const min = Math.max(8, Math.min(3600, Number(delays.min) || 8));
  const max = Math.max(8, Math.min(3600, Number(delays.max) || 15));
  const lower = Math.min(min, max);
  const upper = Math.max(min, max);
  const batch = Math.max(1, Math.min(20, Number.parseInt(delays.batch, 10) || 15));
  const pause = Math.max(60, Math.min(86_400, Number.parseInt(delays.pause, 10) || 60));
  return {
    mode,
    recipients,
    messages,
    attachment,
    delays: { min: lower, max: upper, batch, pause },
    scheduledAt: payload.scheduled_at ? new Date(payload.scheduled_at).toISOString() : null,
    name: String(payload.name || '').slice(0, 80)
  };
}

function formatLocalParts(now = new Date()) {
  const hour = Number(new Intl.DateTimeFormat('en-US', { timeZone: 'America/Sao_Paulo', hour: '2-digit', hour12: false }).format(now));
  return {
    data: new Intl.DateTimeFormat('pt-BR', { timeZone: 'America/Sao_Paulo', day: '2-digit', month: '2-digit', year: 'numeric' }).format(now),
    hora: new Intl.DateTimeFormat('pt-BR', { timeZone: 'America/Sao_Paulo', hour: '2-digit', minute: '2-digit', hour12: false }).format(now),
    saudacao: hour < 12 ? 'Bom dia' : hour < 18 ? 'Boa tarde' : 'Boa noite'
  };
}

function renderTemplate(text, recipient, now = new Date()) {
  const local = formatLocalParts(now);
  const values = {
    nome: recipient.name || '',
    numero: recipient.number || recipient.groupId || '',
    data: local.data,
    hora: local.hora,
    saudacao: local.saudacao,
    random_num: String(randomInt(1000, 10_000)),
    grupo: recipient.name || '',
    ...cleanVariables(recipient.variables)
  };
  return String(text || '').replace(/\{([A-Za-z0-9_ -]{1,40})\}/g, (match, rawKey) => {
    const key = String(rawKey).toLowerCase().replace(/[ -]+/g, '_');
    return Object.hasOwn(values, key) ? values[key] : match;
  });
}

function buildMediaContent(attachment, caption) {
  if (!attachment) return null;
  const finalCaption = String(caption || attachment.caption || '').slice(0, 1024);
  if (attachment.type === 'audio' || attachment.mime.startsWith('audio/')) return { audio: attachment.buffer, mimetype: attachment.mime, ptt: false };
  if (attachment.type === 'doc' || (!attachment.mime.startsWith('image/') && !attachment.mime.startsWith('video/'))) {
    return { document: attachment.buffer, mimetype: attachment.mime, fileName: attachment.name, caption: finalCaption };
  }
  if (attachment.mime.startsWith('video/')) return { video: attachment.buffer, mimetype: attachment.mime, caption: finalCaption };
  if (!attachment.mime.startsWith('image/')) throw new HttpError(400, 'O tipo MIME do arquivo não é uma imagem válida.');
  return { image: attachment.buffer, mimetype: attachment.mime, caption: finalCaption };
}

function wait(milliseconds) {
  return new Promise(resolve => setTimeout(resolve, milliseconds));
}

async function waitForResume(job, milliseconds = 0) {
  let remaining = Math.max(0, milliseconds);
  while (!job.stopRequested && (job.pauseRequested || remaining > 0)) {
    if (job.pauseRequested) job.status = 'paused';
    else if (job.status === 'paused') job.status = 'running';
    const slice = Math.min(250, remaining || 250);
    await wait(slice);
    if (remaining > 0) remaining -= slice;
  }
  if (!job.stopRequested && job.status === 'paused') job.status = 'running';
}

function publicJob(job) {
  if (!job) return { status: 'idle', sent: 0, failed: 0, total: 0, progress: 0 };
  return {
    job_id: job.id,
    status: job.status,
    sent: job.sent,
    failed: job.failed,
    total: job.total,
    progress: job.total ? Math.round(((job.sent + job.failed) / job.total) * 100) : 0,
    message: job.message,
    started_at: job.startedAt,
    updated_at: job.updatedAt
  };
}

async function runJob(job, campaign) {
  if (activeJob && activeJob.id !== job.id && ['queued', 'running', 'paused'].includes(activeJob.status)) {
    job.status = 'failed';
    job.message = 'Outro envio já está em andamento.';
    job.updatedAt = new Date().toISOString();
    return;
  }
  activeJob = job;
  job.status = 'running';
  job.startedAt = new Date().toISOString();
  job.updatedAt = job.startedAt;
  const current = requireConnected();
  let joinedGroups = null;
  if (campaign.mode === 'groups') {
    const groups = await current.groupFetchAllParticipating();
    joinedGroups = new Set(Object.keys(groups || {}));
    const missing = campaign.recipients.find(item => !joinedGroups.has(item.groupId));
    if (missing) {
      job.status = 'failed';
      job.message = 'Um ou mais grupos não pertencem à sessão conectada.';
      job.updatedAt = new Date().toISOString();
      activeJob = null;
      return;
    }
  }
  try {
    for (let index = 0; index < campaign.recipients.length; index++) {
      await waitForResume(job);
      if (job.stopRequested) break;
      if (index > 0) {
        const seconds = randomInt(campaign.delays.min, campaign.delays.max + 1);
        await waitForResume(job, seconds * 1000);
        if (job.stopRequested) break;
      }
      const recipient = campaign.recipients[index];
      const message = campaign.messages[index % campaign.messages.length];
      const text = renderTemplate(message.text, recipient);
      try {
        const media = buildMediaContent(campaign.attachment, text || campaign.attachment?.caption || '');
        if (media) {
          await current.sendMessage(recipient.jid, media);
        } else if (text.trim()) {
          await current.sendMessage(recipient.jid, { text });
        }
        if (message.poll) {
          if (media || text.trim()) await wait(1000);
          await current.sendMessage(recipient.jid, {
            poll: { name: renderTemplate(message.poll.question, recipient), values: message.poll.options, selectableCount: 1 }
          });
        }
        job.sent++;
      } catch (error) {
        job.failed++;
        job.lastError = String(error?.message || 'Falha no envio').slice(0, 160);
      }
      job.updatedAt = new Date().toISOString();
      if ((index + 1) % campaign.delays.batch === 0 && index + 1 < campaign.recipients.length && !job.stopRequested) {
        await waitForResume(job, campaign.delays.pause * 1000);
      }
    }
    job.status = job.stopRequested ? 'stopped' : job.failed ? 'completed_with_errors' : 'completed';
    job.message = job.stopRequested ? 'Campanha interrompida pelo usuário.' : job.failed ? 'Campanha concluída com alguns erros.' : 'Campanha concluída.';
  } catch (error) {
    job.status = 'failed';
    job.message = String(error?.message || 'Falha ao executar a campanha.').slice(0, 200);
  } finally {
    job.updatedAt = new Date().toISOString();
    if (activeJob?.id === job.id) activeJob = null;
  }
}

function createJob(payload) {
  const campaign = prepareCampaign(payload);
  requireConnected();
  if (activeJob && ['queued', 'running', 'paused'].includes(activeJob.status)) throw new HttpError(409, 'Aguarde ou interrompa a campanha atual antes de iniciar outra.');
  const job = {
    id: randomUUID(), status: 'queued', sent: 0, failed: 0, total: campaign.recipients.length,
    message: 'Campanha na fila local.', updatedAt: new Date().toISOString(), stopRequested: false, pauseRequested: false
  };
  jobs.set(job.id, job);
  latestJob = job;
  while (jobs.size > 50) jobs.delete(jobs.keys().next().value);
  setImmediate(() => runJob(job, campaign).catch(error => {
    job.status = 'failed';
    job.message = String(error?.message || 'Falha no worker.').slice(0, 200);
    job.updatedAt = new Date().toISOString();
    if (activeJob?.id === job.id) activeJob = null;
  }));
  return job;
}

async function loadSchedules() {
  if (schedulesLoaded) return schedules;
  schedulesLoaded = true;
  try {
    const parsed = JSON.parse(await fs.readFile(SCHEDULES_FILE, 'utf8'));
    schedules = Array.isArray(parsed) ? parsed : [];
  } catch (error) {
    if (error?.code !== 'ENOENT') console.error('Não foi possível ler schedules.json; as agendas permanecem vazias.');
    schedules = [];
  }
  return schedules;
}

async function saveSchedules() {
  const temp = `${SCHEDULES_FILE}.tmp`;
  await fs.writeFile(temp, JSON.stringify(schedules, null, 2), { encoding: 'utf8', mode: 0o600 });
  await fs.rename(temp, SCHEDULES_FILE);
  try { await fs.chmod(SCHEDULES_FILE, 0o600); } catch { /* best effort */ }
}

function publicSchedule(item) {
  return {
    id: item.id,
    schedule_id: item.id,
    name: item.name,
    status: item.status,
    scheduled_at: item.scheduled_at,
    job_id: item.job_id || null,
    error: item.error || null
  };
}

async function dispatchSchedule(item) {
  try {
    const job = createJob(item.payload);
    item.job_id = job.id;
    item.status = 'running';
    item.error = null;
  } catch (error) {
    if (error instanceof HttpError && error.status === 409) {
      item.status = 'waiting_connection';
      item.error = error.message;
    } else {
      item.status = 'failed';
      item.error = String(error?.message || 'Falha ao iniciar agendamento.').slice(0, 160);
    }
  }
  await saveSchedules();
}

async function tickSchedules() {
  try {
    await loadSchedules();
    const now = Date.now();
    for (const item of schedules) {
      if (!['scheduled', 'waiting_connection'].includes(item.status)) continue;
      if (Date.parse(item.scheduled_at) > now) continue;
      await dispatchSchedule(item);
    }
    for (const item of schedules) {
      if (item.status !== 'running' || !item.job_id) continue;
      const job = jobs.get(item.job_id);
      if (job && ['completed', 'completed_with_errors', 'stopped', 'failed'].includes(job.status)) {
        item.status = job.status;
        await saveSchedules();
      }
    }
  } catch (error) {
    console.error('Erro ao processar agendamentos:', String(error?.message || 'unknown'));
  }
}

function scheduleInput(body) {
  const campaign = prepareCampaign(body);
  const scheduledAt = new Date(body.scheduled_at || '').getTime();
  if (!Number.isFinite(scheduledAt) || scheduledAt <= Date.now()) throw new HttpError(400, 'O agendamento precisa estar em uma data futura válida.');
  campaign.scheduledAt = new Date(scheduledAt).toISOString();
  campaign.name = String(body.name || 'Campanha agendada').trim().slice(0, 80);
  return campaign;
}

async function handleTool(toolId, body) {
  const allowed = new Set(['e1', 'e2', 'e3', 'e4', 'e5', 'g1', 'g2', 'g3', 'g4', 'g5', 'a1', 'a2', 'a3', 'a4', 'a5', 'l1', 'l2', 'l3', 'l4', 'l5']);
  if (!allowed.has(toolId)) throw new HttpError(404, 'Ferramenta desconhecida.');
  if (toolId === 'e1') return { groups: await getGroups(), message: 'Grupos da sessão conectada carregados. O worker não estima atividade nem inventa membros.' };
  if (toolId === 'e2') return { contacts: [...contactsCache.entries()].map(([id, contact]) => ({ id, ...contact })), message: 'Contatos recebidos pela sessão atual do WhatsApp.' };
  if (toolId === 'e4') return { conversations: [...chatsCache.values()], message: 'Conversas presentes no cache da sessão atual.' };
  if (toolId === 'g4') {
    const query = String(body.query || '').trim().toLowerCase();
    const groups = await getGroups();
    return { groups: query ? groups.filter(group => group.name.toLowerCase().includes(query)) : groups, message: 'Pesquisa limitada aos grupos em que a conta já participa.' };
  }
  if (toolId === 'a2') {
    const numbers = Array.isArray(body.numbers) ? body.numbers : [];
    const seen = new Set();
    const valid = [];
    const invalid = [];
    for (const value of numbers) {
      const digits = String(value || '').replace(/\D/g, '');
      if (!/^\d{10,15}$/.test(digits) || seen.has(digits)) invalid.push(String(value || ''));
      else { seen.add(digits); valid.push(digits); }
    }
    return { valid, invalid, message: `${valid.length} número(s) válido(s), ${invalid.length} inválido(s) ou duplicado(s).` };
  }
  if (toolId === 'a3' || toolId === 'a4') {
    return { message: 'Este recurso só oferece cadência responsável. Não simula atividade, não contorna limites e não envia mensagens sem confirmação.' };
  }
  if (toolId === 'l5') {
    await loadSchedules();
    return { schedules: schedules.map(publicSchedule), message: 'Agendamentos locais do worker.' };
  }
  if (toolId === 'l4') {
    const raw = Array.isArray(body.links) ? body.links : [];
    if (!raw.length || raw.length > 10) throw new HttpError(400, 'Informe de 1 a 10 convites de grupo para validar.');
    const client = requireConnected();
    const results = [];
    for (const value of raw) {
      const text = String(value || '').trim();
      const code = text.match(/(?:chat\.whatsapp\.com\/|^)([A-Za-z0-9_-]{10,})/)?.[1];
      if (!code) { results.push({ input: text.slice(0, 120), valid: false }); continue; }
      try {
        const info = await client.groupGetInviteInfo(code);
        results.push({ input: text.slice(0, 120), valid: true, name: String(info.subject || ''), id: String(info.id || '') });
      } catch {
        results.push({ input: text.slice(0, 120), valid: false });
      }
    }
    return { results, message: 'Convites verificados sem ingressar nos grupos.' };
  }
  if (toolId === 'a1') return { message: 'Bot de resposta automática não está ativo: configure regras explícitas e contatos autorizados antes de habilitar respostas.' };
  if (toolId === 'e3') throw new HttpError(501, 'A API não fornece presença ou atividade histórica confiável; este worker não inventa esse dado.');
  if (toolId === 'e5') throw new HttpError(501, 'O worker não mantém histórico de enquetes. Relatórios só ficam disponíveis após integrar uma fonte autorizada de dados.');
  if (['g1', 'g2', 'g3', 'g5', 'l1', 'l2', 'l3'].includes(toolId)) {
    throw new HttpError(501, 'Esta ferramenta não é executada pelo worker local. Nenhum scraping, ingresso em grupo ou adição em massa será simulado.');
  }
  return { message: 'Ação recebida.' };
}

function normalizeMediaUrl(value) {
  if (value == null || String(value).trim() === '') return '';
  let url;
  try { url = new URL(String(value).trim()); } catch { throw new HttpError(400, 'mediaUrl precisa ser uma URL HTTPS válida.'); }
  const host = url.hostname.toLowerCase().replace(/^\[|\]$/g, '');
  if (url.protocol !== 'https:' || url.username || url.password || url.href.length > 2048 || isLoopbackHost(host) || host.endsWith('.local') || host.includes(':')) {
    throw new HttpError(400, 'mediaUrl precisa ser uma URL HTTPS pública, sem credenciais nem endereço local.');
  }
  return url.toString();
}

function directMediaPayload(mediaUrl, caption) {
  const url = new URL(mediaUrl);
  const name = path.basename(url.pathname) || 'arquivo';
  const ext = name.split('.').pop().toLowerCase();
  if (['png', 'jpg', 'jpeg', 'gif', 'webp'].includes(ext)) return { image: { url: mediaUrl }, caption };
  if (['mp4', 'mov', 'webm', '3gp'].includes(ext)) return { video: { url: mediaUrl }, caption };
  if (['mp3', 'm4a', 'ogg', 'opus', 'wav', 'aac'].includes(ext)) return { audio: { url: mediaUrl }, ptt: false };
  return { document: { url: mediaUrl }, fileName: name.slice(0, 120), caption };
}

async function sendDirectMessage(payload) {
  if (!payload || typeof payload !== 'object') throw new HttpError(400, 'Corpo de envio inválido.');
  const phone = normalizePhone(String(payload.phone || '').replace(/\D/g, ''));
  const message = String(payload.message || '').slice(0, MAX_MESSAGE_LENGTH);
  const mediaUrl = normalizeMediaUrl(payload.mediaUrl);
  const poll = cleanPoll(payload.poll);
  if (!message.trim() && !mediaUrl && !poll) throw new HttpError(400, 'Inclua uma mensagem, mediaUrl ou enquete.');
  const client = requireConnected();
  const jid = `${phone}@s.whatsapp.net`;
  let result = null;
  if (mediaUrl) result = await client.sendMessage(jid, directMediaPayload(mediaUrl, message));
  else if (message.trim()) result = await client.sendMessage(jid, { text: message });
  if (poll) {
    result = await client.sendMessage(jid, { poll: { name: poll.question, values: poll.options, selectableCount: 1 } });
  }
  return { ok: true, ...(result?.key?.id ? { messageId: String(result.key.id) } : {}) };
}

async function disconnectSession() {
  manualDisconnect = true;
  pairingRequested = false;
  requestedPhone = '';
  if (reconnectTimer) clearTimeout(reconnectTimer);
  reconnectTimer = null;
  const oldSocket = socket;
  socket = null;
  currentUser = null;
  connectionState = 'disconnected';
  if (activeJob && ['queued', 'running', 'paused'].includes(activeJob.status)) activeJob.stopRequested = true;
  try { await oldSocket?.logout(); } catch { try { await oldSocket?.end(new Error('Sessão encerrada pelo usuário.')); } catch { /* ignore */ } }
  await fs.rm(AUTH_DIR, { recursive: true, force: true });
  authState = null;
  return sessionStatus();
}

app.get('/healthz', (_req, res) => res.json({ ok: true, service: 'was-a-sender-worker', version: '1.0.0' }));
app.get(['/session/status', '/v1/session/status', '/v1/sessions/:id'], (_req, res) => res.json(sessionStatus()));
app.post(['/pair-code', '/v1/sessions/pairing-code'], asyncRoute(async (req, res) => {
  const phone = normalizePhone(req.body?.phone);
  if (connectionState === 'connected') throw new HttpError(409, 'A sessão já está conectada. Desconecte antes de parear outra conta.');
  if (pairingPromise) throw new HttpError(409, 'Uma solicitação de pareamento já está em andamento.');
  pairingPromise = (async () => {
    const client = await ensureSocket();
    if (authState?.creds?.registered || client.user) throw new HttpError(409, 'A sessão já possui uma conta vinculada.');
    await withTimeout(client.waitForSocketOpen(), 25_000, 'Tempo esgotado ao conectar ao WhatsApp. Confira a rede e tente novamente.');
    const rawCode = await client.requestPairingCode(phone);
    const code = formatPairCode(rawCode);
    requestedPhone = phone;
    pairingRequested = true;
    connectionState = 'awaiting_code';
    return { code, status: 'awaiting_code', phone, session_id: 'local', expires_in: 60 };
  })();
  try {
    const result = await pairingPromise;
    return res.status(202).json(result);
  } finally {
    pairingPromise = null;
  }
}));
app.post(['/session/disconnect', '/v1/sessions/:id/disconnect'], asyncRoute(async (_req, res) => res.json(await disconnectSession())));
app.post('/v1/sessions/:id/confirm', (_req, res) => res.status(connectionState === 'connected' ? 200 : 202).json(sessionStatus()));

app.get(['/groups', '/v1/groups'], asyncRoute(async (_req, res) => res.json({ groups: await getGroups() })));
app.post('/v1/groups/extract', asyncRoute(async (_req, res) => res.json({ groups: await getGroups() })));

app.post('/send', async (req, res) => {
  try { return res.json(await sendDirectMessage(req.body)); }
  catch (error) {
    const status = Number(error?.status || 502);
    return res.status(status).json({ ok: false, error: String(error?.message || 'Falha ao enviar a mensagem pelo worker.') });
  }
});

app.post(['/campaigns/start', '/v1/campaigns'], asyncRoute(async (req, res) => {
  const job = createJob(req.body);
  res.status(202).json({ job_id: job.id, id: job.id, status: job.status, message: 'Campanha aceita pelo worker local.' });
}));
app.get(['/campaigns/status', '/v1/campaigns/status'], (_req, res) => res.json(publicJob(latestJob)));
app.get('/v1/campaigns/:id', (req, res) => {
  const job = jobs.get(String(req.params.id));
  if (!job) return res.status(404).json({ error: 'Campanha não encontrada.' });
  return res.json(publicJob(job));
});
app.post(['/campaigns/pause', '/v1/campaigns/pause'], (req, res, next) => {
  try {
    const job = jobs.get(String(req.body?.job_id || activeJob?.id || ''));
    if (!job || !['queued', 'running', 'paused'].includes(job.status)) throw new HttpError(404, 'Não há campanha ativa para pausar.');
    const action = String(req.body?.action || 'toggle');
    job.pauseRequested = action === 'pause' ? true : action === 'resume' ? false : !job.pauseRequested;
    job.status = job.pauseRequested ? 'paused' : 'running';
    job.updatedAt = new Date().toISOString();
    return res.json(publicJob(job));
  } catch (error) { return next(error); }
});
app.post(['/campaigns/stop', '/v1/campaigns/stop'], (req, res, next) => {
  try {
    const job = jobs.get(String(req.body?.job_id || activeJob?.id || ''));
    if (!job || !['queued', 'running', 'paused'].includes(job.status)) throw new HttpError(404, 'Não há campanha ativa para interromper.');
    job.stopRequested = true;
    job.pauseRequested = false;
    job.updatedAt = new Date().toISOString();
    return res.json(publicJob(job));
  } catch (error) { return next(error); }
});

app.get('/v1/schedules', asyncRoute(async (_req, res) => {
  await loadSchedules();
  res.json({ schedules: schedules.map(publicSchedule) });
}));
app.post('/v1/schedules', asyncRoute(async (req, res) => {
  await loadSchedules();
  const campaign = scheduleInput(req.body);
  const item = {
    id: randomUUID(), name: campaign.name || 'Campanha agendada', scheduled_at: campaign.scheduledAt,
    status: 'scheduled', job_id: null, error: null,
    payload: { ...req.body, scheduled_at: campaign.scheduledAt }
  };
  schedules.push(item);
  await saveSchedules();
  res.status(201).json(publicSchedule(item));
}));
app.put('/v1/schedules/:id', asyncRoute(async (req, res) => {
  await loadSchedules();
  const item = schedules.find(value => value.id === String(req.params.id));
  if (!item) throw new HttpError(404, 'Agendamento não encontrado.');
  if (item.status === 'running') throw new HttpError(409, 'Não é possível alterar um agendamento em execução.');
  const campaign = scheduleInput(req.body);
  item.name = campaign.name || item.name;
  item.scheduled_at = campaign.scheduledAt;
  item.payload = { ...req.body, scheduled_at: campaign.scheduledAt };
  item.status = 'scheduled';
  item.job_id = null;
  item.error = null;
  await saveSchedules();
  res.json(publicSchedule(item));
}));
app.post('/v1/schedules/:id/run', asyncRoute(async (req, res) => {
  await loadSchedules();
  const item = schedules.find(value => value.id === String(req.params.id));
  if (!item) throw new HttpError(404, 'Agendamento não encontrado.');
  const job = createJob(item.payload);
  item.job_id = job.id;
  item.status = 'running';
  item.error = null;
  await saveSchedules();
  res.status(202).json({ ...publicSchedule(item), job_id: job.id });
}));

app.post('/v1/tools/:id', asyncRoute(async (req, res) => {
  const result = await handleTool(String(req.params.id), req.body || {});
  res.json(result);
}));

app.use((error, req, res, _next) => {
  const status = Number(error?.status || (error?.type === 'entity.too.large' ? 413 : 500));
  const exactMessage = String(error?.message || 'Solicitação inválida.');
  const message = status >= 500 ? 'O worker local não conseguiu concluir a solicitação.' : exactMessage;
  if (status >= 500) console.error('Worker request failed:', exactMessage);
  if (req.path === '/send') return res.status(status).json({ ok: false, error: exactMessage });
  res.status(status).json({ error: message });
});

export { app, normalizePhone, formatPairCode, normalizeMediaUrl, prepareCampaign, renderTemplate, isPrivateIpv4, sessionStatus, publicJob, startWorker, stopWorker };

async function startWorker() {
  if (!Number.isInteger(PORT) || PORT < 1 || PORT > 65535) throw new Error('PORT precisa estar entre 1 e 65535.');
  if (!isLoopbackOnlyHost(HOST) && !WORKER_TOKEN) throw new Error('Defina WORKER_TOKEN antes de expor o worker na rede local; use HOST=127.0.0.1 para modo somente neste dispositivo.');
  await fs.mkdir(AUTH_DIR, { recursive: true, mode: 0o700 });
  await loadSchedules();
  server = await new Promise((resolve, reject) => {
    const instance = app.listen(PORT, HOST, () => resolve(instance));
    instance.once('error', reject);
  });
  console.log(`Was a Sender Worker ouvindo em http://${HOST}:${PORT}`);
  schedulerTimer = setInterval(() => { void tickSchedules(); }, 5_000);
  schedulerTimer.unref?.();
  try {
    await fs.access(path.join(AUTH_DIR, 'creds.json'));
    void ensureSocket().catch(() => { connectionState = 'connecting'; scheduleReconnect(); });
  } catch { /* primeira execução: o usuário iniciará o pareamento */ }
  return server;
}

async function stopWorker() {
  manualDisconnect = true;
  if (schedulerTimer) clearInterval(schedulerTimer);
  if (reconnectTimer) clearTimeout(reconnectTimer);
  schedulerTimer = null;
  reconnectTimer = null;
  if (activeJob && ['queued', 'running', 'paused'].includes(activeJob.status)) activeJob.stopRequested = true;
  const oldSocket = socket;
  socket = null;
  try { await oldSocket?.end(new Error('Worker encerrado.')); } catch { /* ignore */ }
  if (server) await new Promise(resolve => server.close(resolve));
  server = null;
}

const isMain = process.argv[1] && pathToFileURL(path.resolve(process.argv[1])).href === import.meta.url;
if (isMain) {
  startWorker().catch(error => {
    console.error(String(error?.message || 'Falha ao iniciar worker.'));
    process.exitCode = 1;
  });
}
