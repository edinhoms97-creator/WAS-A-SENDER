import express from 'express';
import cors from 'cors';
import makeWASocket, { DisconnectReason, useMultiFileAuthState } from '@whiskeysockets/baileys';
import pino from 'pino';
import { randomInt, randomUUID, timingSafeEqual } from 'node:crypto';
import fs from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const HOST = String(process.env.HOST || '127.0.0.1');
const PORT = Number(process.env.PORT || 3000);
const TOKEN = String(process.env.WORKER_TOKEN || '');
const ROOT = process.cwd();
const AUTH = path.join(ROOT, 'auth_info');
const SCHEDULES = path.join(ROOT, 'schedules.json');
const LOG_FILE = path.join(ROOT, 'worker.log');
const MAX_RECIPIENTS = 25;
const MAX_FILE = 15 * 1024 * 1024;
const app = express();
let socket, authState, starting, retryTimer, scheduleTimer, manual = false, pairing = false;
let state = 'disconnected', phone = '', user = null, latestJob = null, activeJob = null;
const jobs = new Map();
const contactsCache = new Map();
const chatsCache = new Map();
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
  if (['capacitor://localhost', 'ionic://localhost', 'http://localhost', 'http://127.0.0.1'].includes(origin)) return callback(null, true);
  try { return callback(null, ['http:', 'https:'].includes(new URL(origin).protocol) && privateHost(new URL(origin).hostname)); }
  catch { return callback(null, false); }
}
app.disable('x-powered-by');
app.use(cors({ origin: corsOrigin, methods: ['GET', 'POST', 'PUT', 'OPTIONS'], allowedHeaders: ['Accept', 'Authorization', 'Content-Type'], maxAge: 600 }));
app.use(express.json({ limit: '22mb', strict: true }));
app.use(async (req, res, next) => {
  if (req.path === '/healthz' || !TOKEN) return next();
  const got = Buffer.from(String(req.get('authorization') || '').replace(/^Bearer\s+/i, ''));
  const want = Buffer.from(TOKEN);
  if (!got.length || got.length !== want.length || !timingSafeEqual(got, want)) {
    const failure = sendError('Token do worker inválido ou ausente.', 401, 'WORKER_TOKEN_REQUIRED');
    if (req.path === '/send') {
      console.error('[worker] POST /send authorization', failure);
      await logWorkerError('POST /send authorization', failure, { status: 401, destination: String(req.body?.phone || req.body?.jid || '').slice(0, 100), userAgent: String(req.get('user-agent') || '').slice(0, 160) });
      return res.status(401).json({ ok: false, error: failure.message, code: failure.code });
    }
    return res.status(401).json({ error: failure.message, code: failure.code });
  }
  next();
});
function error(res, e, status = 400) {
  const message = String(e?.message || 'Solicitação inválida.');
  const code = e?.code == null ? '' : String(e.code);
  const details = typeof e?.details === 'string' ? e.details : '';
  return res.status(status).json({ error: message, ...(code ? { code } : {}), ...(details ? { details } : {}) });
}
function sendError(message, status, code, details = '') {
  return Object.assign(new Error(String(message || 'Falha desconhecida do worker.')), {
    status: Number(status) || 500,
    code: String(code || 'WORKER_ERROR'),
    ...(details ? { details: String(details) } : {})
  });
}
function diagnosticError(cause, stage, status = 502, fallbackCode = 'BAILEYS_ERROR', context = {}) {
  const original = cause instanceof Error ? cause : new Error(String(cause ?? 'Erro sem mensagem'));
  const originalCode = original.code ?? original.output?.statusCode ?? original.statusCode;
  const code = originalCode == null ? fallbackCode : String(originalCode);
  const details = [
    `stage=${stage}`,
    ...Object.entries(context).map(([key, value]) => `${key}=${String(value)}`),
    `cause=${original.name || 'Error'}: ${original.message}`,
    original.stack || ''
  ].filter(Boolean).join('\n').slice(0, 12_000);
  const wrapped = sendError(original.message || `Falha durante ${stage}.`, status, code, details);
  wrapped.cause = original;
  wrapped.stage = stage;
  return wrapped;
}
async function logWorkerError(event, cause, context = {}, logPath = LOG_FILE) {
  const original = cause instanceof Error ? cause : new Error(String(cause ?? 'Erro sem mensagem'));
  const record = {
    at: new Date().toISOString(),
    level: 'error',
    event: String(event),
    context,
    error: {
      name: original.name || 'Error',
      message: String(original.message || ''),
      code: original.code == null ? null : String(original.code),
      status: Number(original.status || original.statusCode || original.output?.statusCode) || null,
      details: typeof original.details === 'string' ? original.details : null,
      stack: String(original.stack || ''),
      cause: original.cause ? {
        name: String(original.cause.name || 'Error'),
        message: String(original.cause.message || original.cause),
        code: original.cause.code == null ? null : String(original.cause.code),
        stack: String(original.cause.stack || '')
      } : null
    }
  };
  const line = JSON.stringify(record);
  try {
    await fs.appendFile(logPath, `${line}\n`, { encoding: 'utf8', mode: 0o600 });
    await fs.chmod(logPath, 0o600).catch(() => {});
  } catch (writeError) {
    console.error('Não foi possível gravar worker.log:', writeError);
  }
  return record;
}
function phoneStatus() {
  const jid = String(user?.id || socket?.user?.id || '');
  const fromSession = jid ? jid.split(':')[0].split('@')[0] : '';
  return { status: state, session_id: 'local', phone: fromSession || phone || null, name: user?.name || user?.notify || null };
}
function formatPairCode(value) {
  const code = String(value || '').replace(/[-\s]/g, '').toUpperCase();
  if (!/^[A-Z0-9]{8}$/.test(code)) throw new Error('O WhatsApp não retornou um código alfanumérico válido de 8 caracteres.');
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
    client.ev.on('contacts.upsert', records => cacheContacts(records));
    client.ev.on('contacts.update', records => cacheContacts(records));
    client.ev.on('chats.upsert', records => cacheChats(records));
    client.ev.on('messaging-history.set', event => {
      cacheContacts(event?.contacts || []);
      cacheChats(event?.chats || []);
    });
    return client;
  })().finally(() => { starting = null; });
  return starting;
}
function requireConnected() {
  if (!socket || state !== 'connected') throw sendError('Pareie uma conta antes de consultar os dados do WhatsApp.', 409, 'SESSION_NOT_CONNECTED');
  return socket;
}
function cacheContacts(records) {
  if (!Array.isArray(records)) return;
  for (const record of records) {
    const id = String(record?.id || record?.lid || record?.phoneNumber || '');
    if (!id || id.endsWith('@g.us') || id.endsWith('@broadcast')) continue;
    const phoneJid = String(record?.phoneNumber || (id.endsWith('@s.whatsapp.net') ? id : '')).split(':')[0];
    contactsCache.set(id, {
      id,
      number: phoneJid ? phoneJid.split('@')[0].replace(/\D/g, '') : '',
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
async function groups() {
  const client = requireConnected();
  const values = await client.groupFetchAllParticipating();
  return Object.entries(values || {}).map(([id, group]) => ({ id, name: String(group.subject || group.name || id), participants_count: group.participants?.length || 0, can_send: true })).sort((a, b) => a.name.localeCompare(b.name));
}
function localDateParts() {
  const now = new Date();
  const hour = Number(new Intl.DateTimeFormat('en-US', { timeZone: 'America/Sao_Paulo', hour: '2-digit', hour12: false }).format(now));
  return { data: new Intl.DateTimeFormat('pt-BR', { timeZone: 'America/Sao_Paulo' }).format(now), hora: new Intl.DateTimeFormat('pt-BR', { timeZone: 'America/Sao_Paulo', hour: '2-digit', minute: '2-digit', hour12: false }).format(now), saudacao: hour < 12 ? 'Bom dia' : hour < 18 ? 'Boa tarde' : 'Boa noite' };
}
function template(text, recipient) {
  const parts = localDateParts();
  const values = { nome: recipient.name || '', numero: recipient.number || recipient.groupId || '', grupo: recipient.name || '', ...parts, random_num: String(randomInt(1000, 10000)), ...cleanVariables(recipient.variables) };
  return String(text || '').replace(/\{([A-Za-z0-9_ -]{1,40})\}/g, (match, rawKey) => {
    const key = String(rawKey).toLowerCase().replace(/[ -]+/g, '_');
    return Object.hasOwn(values, key) ? values[key] : match;
  });
}
function cleanPoll(poll) {
  if (!poll || typeof poll !== 'object') return null;
  const question = String(poll.question || '').trim().slice(0, 180);
  const options = Array.isArray(poll.options) ? poll.options.map(v => String(v?.text ?? v ?? '').trim()).filter(Boolean).slice(0, 12) : [];
  if (!question && !options.length) return null;
  if (!question || options.length < 2) throw new Error('Enquete precisa de pergunta e duas opções.');
  return { question, options };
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
function prepare(body) {
  const mode = body.mode;
  if (!['chat', 'groups'].includes(mode)) throw new Error('Modo inválido.');
  if (!Array.isArray(body.recipients) || !body.recipients.length || body.recipients.length > MAX_RECIPIENTS) throw new Error(`Selecione de 1 a ${MAX_RECIPIENTS} destinatários.`);
  const recipients = body.recipients.map((item, i) => {
    if (mode === 'chat') {
      const number = String(item.number || '').replace(/\D/g, '');
      if (!/^\d{10,15}$/.test(number) || item.consent !== true) throw new Error(`Telefone ou opt-in inválido no contato ${i + 1}.`);
      return { jid: `${number}@s.whatsapp.net`, number, name: String(item.name || '').slice(0, 80), variables: cleanVariables(item.variables) };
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
function normalizeMediaUrl(value) {
  if (value == null || String(value).trim() === '') return '';
  let url;
  try { url = new URL(String(value).trim()); } catch { throw sendError('mediaUrl precisa ser uma URL HTTPS válida.', 400, 'INVALID_MEDIA_URL'); }
  const host = url.hostname.toLowerCase().replace(/^\[|\]$/g, '');
  if (url.protocol !== 'https:' || url.username || url.password || url.href.length > 2048 || privateHost(host) || host.includes(':')) throw sendError('mediaUrl precisa ser uma URL HTTPS pública, sem credenciais nem endereço local.', 400, 'INVALID_MEDIA_URL');
  return url.toString();
}
function directMediaPayload(mediaUrl, caption) {
  const url = new URL(mediaUrl), name = path.basename(url.pathname) || 'arquivo', ext = name.split('.').pop().toLowerCase();
  if (['png', 'jpg', 'jpeg', 'gif', 'webp'].includes(ext)) return { image: { url: mediaUrl }, caption };
  if (['mp4', 'mov', 'webm', '3gp'].includes(ext)) return { video: { url: mediaUrl }, caption };
  if (['mp3', 'm4a', 'ogg', 'opus', 'wav', 'aac'].includes(ext)) return { audio: { url: mediaUrl }, ptt: false };
  return { document: { url: mediaUrl }, fileName: name.slice(0, 120), caption };
}
function normalizeSendDestination(value) {
  const input = String(value ?? '').trim();
  const lidMatch = input.match(/^([0-9a-z._-]+)(?::\d+)?@lid$/i);
  if (lidMatch) return { kind: 'lid', phone: '', jid: `${lidMatch[1]}@lid` };
  if (/@(?:g\.us|broadcast|newsletter)$/i.test(input)) throw sendError('Este endpoint aceita somente destinatários individuais, não grupos ou broadcasts.', 400, 'INVALID_DESTINATION');
  if (input.includes('@') && !/@s\.whatsapp\.net$/i.test(input)) throw sendError('JID não suportado. Use um número de telefone, @s.whatsapp.net ou @lid.', 400, 'INVALID_DESTINATION');

  const explicitJid = /@s\.whatsapp\.net$/i.test(input);
  const userPart = explicitJid ? input.slice(0, input.lastIndexOf('@')).split(':')[0] : input;
  const prefixedWithPlus = userPart.startsWith('+');
  let digits = userPart.replace(/\D/g, '');
  const prefixedWithInternationalExit = digits.startsWith('00');
  if (prefixedWithInternationalExit) digits = digits.slice(2);
  if (!explicitJid && !prefixedWithPlus && !prefixedWithInternationalExit && (digits.length === 10 || digits.length === 11)) digits = `55${digits}`;
  if (!/^\d{10,15}$/.test(digits)) throw sendError('Informe um número válido com DDI e DDD ou um JID pessoal @s.whatsapp.net/@lid.', 400, 'INVALID_DESTINATION');
  return { kind: 'phone', phone: digits, jid: `${digits}@s.whatsapp.net` };
}
export async function resolveSendJid(client, destination) {
  if (destination.kind === 'lid' || typeof client.onWhatsApp !== 'function') return destination.jid;
  let matches;
  try {
    matches = await client.onWhatsApp(destination.phone);
  } catch (cause) {
    throw diagnosticError(cause, 'sock.onWhatsApp', 502, 'WHATSAPP_LOOKUP_FAILED', { destination: destination.jid });
  }
  const match = Array.isArray(matches) ? matches.find(item => item?.exists === true && typeof item.jid === 'string') : null;
  if (!match) throw sendError(`O número ${destination.phone} não foi encontrado no WhatsApp (onWhatsApp exists=false ou sem correspondência).`, 404, 'WHATSAPP_NUMBER_NOT_REGISTERED', `lookupJid=${destination.jid}; result=${JSON.stringify(matches ?? null)}`);
  const resolved = normalizeSendDestination(match.jid);
  if (resolved.kind === 'lid') return resolved.jid;
  if (resolved.phone !== destination.phone) throw sendError('onWhatsApp retornou um JID que não corresponde ao número consultado.', 502, 'WHATSAPP_LOOKUP_MISMATCH', `requested=${destination.jid}; returned=${String(match.jid)}`);
  return resolved.jid;
}
async function sendDirectMessage(payload, clientOverride = null) {
  if (!payload || typeof payload !== 'object' || Array.isArray(payload)) throw sendError('Corpo de envio inválido.', 400, 'INVALID_BODY');
  const destination = normalizeSendDestination(payload.phone || payload.jid);
  const message = String(payload.message || '').slice(0, 3000);
  const mediaUrl = normalizeMediaUrl(payload.mediaUrl);
  let poll;
  try { poll = cleanPoll(payload.poll); }
  catch (cause) { throw diagnosticError(cause, 'validar poll', 400, 'INVALID_POLL'); }
  if (!message.trim() && !mediaUrl && !poll) throw sendError('Inclua uma mensagem, mediaUrl ou enquete.', 400, 'EMPTY_MESSAGE');
  const client = clientOverride || requireConnected();
  const jid = await resolveSendJid(client, destination);
  let result = null;
  const send = async (content, stage) => {
    try { return await client.sendMessage(jid, content); }
    catch (cause) { throw diagnosticError(cause, `sock.sendMessage (${stage})`, 502, 'BAILEYS_SEND_FAILED', { destination: jid, stage }); }
  };
  if (mediaUrl) result = await send(directMediaPayload(mediaUrl, message), 'media');
  else if (message.trim()) result = await send({ text: message }, 'text');
  if (poll) result = await send({ poll: { name: poll.question, values: poll.options, selectableCount: 1 } }, 'poll');
  return { ok: true, ...(result?.key?.id ? { messageId: String(result.key.id) } : {}) };
}
async function sendEndpoint(payload, { client = null, logger = logWorkerError, context = {} } = {}) {
  try {
    return { status: 200, body: await sendDirectMessage(payload, client) };
  } catch (cause) {
    const failure = cause instanceof Error ? cause : new Error(String(cause ?? 'Erro sem mensagem'));
    const status = Number(failure.status || 500);
    const code = String(failure.code || 'WORKER_SEND_FAILED');
    failure.code = code;
    console.error('[worker] POST /send', failure, { code, details: failure.details || '', cause: failure.cause || null });
    await logger('POST /send', failure, { ...context, status });
    return {
      status,
      body: {
        ok: false,
        error: String(failure.message || 'Falha ao enviar a mensagem pelo worker.'),
        code,
        ...(failure.details ? { details: String(failure.details).slice(0, 12_000) } : {})
      }
    };
  }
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
async function getGroupMembers(groupId) {
  const normalized = String(groupId || '').trim();
  if (!/^\d{5,30}(?:-[\d-]+)?@g\.us$/.test(normalized)) throw sendError('Informe um ID de grupo válido terminado em @g.us.', 400, 'INVALID_GROUP_JID');
  const client = requireConnected();
  const joined = await client.groupFetchAllParticipating();
  if (!Object.hasOwn(joined || {}, normalized)) throw sendError('A sessão conectada não participa deste grupo; nenhum membro foi consultado.', 403, 'GROUP_NOT_JOINED');
  let metadata;
  try { metadata = await client.groupMetadata(normalized); }
  catch (cause) { throw diagnosticError(cause, 'sock.groupMetadata', 502, 'GROUP_METADATA_FAILED', { groupId: normalized }); }
  const members = Array.isArray(metadata?.participants) ? metadata.participants.map(participant => {
    const jid = String(participant?.id || participant?.lid || participant?.phoneNumber || '');
    const phoneJid = String(participant?.phoneNumber || (jid.endsWith('@s.whatsapp.net') ? jid : '')).split(':')[0];
    return {
      jid,
      phone: phoneJid ? phoneJid.split('@')[0].replace(/\D/g, '') : '',
      name: String(participant?.name || participant?.notify || participant?.verifiedName || ''),
      role: participant?.admin === 'superadmin' || participant?.isSuperAdmin ? 'admin' : participant?.admin || participant?.isAdmin ? 'admin' : 'member'
    };
  }) : [];
  return { groupId: normalized, groupName: String(metadata?.subject || normalized), members };
}
async function handleTool(toolId, body = {}) {
  const known = new Set(['e1','e2','e3','e4','e5','g1','g2','g3','g4','g5','a1','a2','a3','a4','a5','l1','l2','l3','l4','l5']);
  if (!known.has(toolId)) throw sendError(`A ferramenta “${String(toolId).slice(0, 40)}” não está mapeada no worker local.`, 501, 'TOOL_NOT_IMPLEMENTED');
  if (toolId === 'e1') return { ...await getGroupMembers(body.group_id), message: 'Membros retornados somente de um grupo em que a sessão participa.' };
  if (toolId === 'e2' || toolId === 'a5') {
    requireConnected();
    return { contacts: [...contactsCache.values()], message: 'Contatos disponíveis no cache da sessão conectada.' };
  }
  if (toolId === 'e4') {
    requireConnected();
    return { conversations: [...chatsCache.values()], message: 'Conversas disponíveis no cache da sessão conectada.' };
  }
  if (toolId === 'g4') {
    const query = String(body.query || '').trim().toLowerCase();
    const available = await groups();
    return { groups: query ? available.filter(group => group.name.toLowerCase().includes(query)) : available, message: 'Grupos em que a sessão conectada já participa.' };
  }
  if (toolId === 'a2') {
    const input = Array.isArray(body.numbers) ? body.numbers : [];
    const seen = new Set(), valid = [], invalid = [];
    for (const raw of input) {
      const digits = String(raw || '').replace(/\D/g, '');
      if (!/^\d{10,15}$/.test(digits) || seen.has(digits)) invalid.push(String(raw || ''));
      else { seen.add(digits); valid.push(digits); }
    }
    return { valid, invalid, message: `${valid.length} número(s) válido(s), ${invalid.length} inválido(s) ou duplicado(s).` };
  }
  if (toolId === 'l5') {
    await fs.access(SCHEDULES).catch(() => {});
    try { schedules = JSON.parse(await fs.readFile(SCHEDULES, 'utf8')); if (!Array.isArray(schedules)) schedules = []; } catch { schedules = []; }
    return { schedules: schedules.map(schedulePublic), message: 'Agendamentos persistidos pelo worker.' };
  }
  if (toolId === 'a3' || toolId === 'a4') return { message: 'A ferramenta está disponível como orientação de cadência responsável; não simula atividade nem contorna limites.' };
  const descriptions = {
    e3: 'A Baileys não fornece presença ou histórico de atividade confiável para esse relatório.',
    e5: 'O worker não persiste respostas de enquetes; conecte uma fonte autorizada de histórico para gerar o relatório.',
    g1: 'Busca na Web não é executada pelo worker local; nenhum scraping será simulado.',
    g2: 'Entrada automática em grupos não é executada; use confirmação manual no WhatsApp.',
    g3: 'Adição em massa de membros não é executada pelo worker local.',
    g5: 'Criação em massa de grupos não é executada pelo worker local.',
    a1: 'O worker não possui regras de resposta automática configuradas.',
    l1: 'Esta automação exige um serviço adicional autorizado, ainda não configurado.',
    l2: 'Esta automação exige um serviço adicional autorizado, ainda não configurado.',
    l3: 'Esta automação exige um serviço adicional autorizado, ainda não configurado.',
    l4: 'Validação de convites não está exposta nesta build do worker local.'
  };
  throw sendError(descriptions[toolId] || `A ferramenta ${toolId} não está implementada neste worker local.`, 501, 'TOOL_NOT_IMPLEMENTED', `tool_id=${toolId}; supported=false; implementation=not_available_in_local_worker`);
}
app.get('/healthz', (_req, res) => res.json({ ok: true, service: 'was-a-sender-worker', version: 'termux-1.0' }));
app.get(['/session/status', '/v1/session/status', '/v1/sessions/:id'], (_req, res) => res.json(phoneStatus()));
app.post(['/pair-code', '/v1/sessions/pairing-code'], async (req, res) => {
  try {
    const digits = String(req.body?.phone || '').replace(/\D/g, '');
    if (!/^\d{10,15}$/.test(digits)) return error(res, sendError('Informe o telefone com DDI e apenas dígitos.', 400, 'INVALID_PHONE'));
    if (state === 'connected' || authState?.creds?.registered) return error(res, sendError('Já há uma conta WhatsApp vinculada.', 409, 'SESSION_ALREADY_CONNECTED'));
    if (pairing) return error(res, sendError('Uma solicitação de pareamento já está em andamento.', 409, 'PAIRING_IN_PROGRESS'));
    pairing = true; phone = digits; state = 'connecting';
    const client = await ensureSocket();
    await timed(client.waitForSocketOpen(), 25000, 'Tempo esgotado ao conectar ao WhatsApp.');
    const code = formatPairCode(await client.requestPairingCode(digits));
    state = 'awaiting_code';
    res.status(202).json({ code, status: state, phone: digits, session_id: 'local', expires_in: 60 });
  } catch (cause) {
    state = socket ? 'connecting' : 'disconnected';
    const failure = cause?.code ? cause : diagnosticError(cause, 'POST /pair-code', Number(cause?.status || 502), 'PAIRING_FAILED', { phone });
    const status = Number(failure.status || 502);
    await logWorkerError('POST /pair-code', failure, { phone, status });
    return error(res, failure, status);
  } finally { pairing = false; }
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
app.get(['/contacts', '/v1/contacts'], (_req, res) => {
  try { requireConnected(); return res.json({ contacts: [...contactsCache.values()] }); }
  catch (e) { return error(res, e, e.status || 500); }
});
app.get(['/conversations', '/v1/conversations'], (_req, res) => {
  try { requireConnected(); return res.json({ conversations: [...chatsCache.values()] }); }
  catch (e) { return error(res, e, e.status || 500); }
});
app.post('/v1/groups/participants', async (req, res) => {
  try { return res.json(await getGroupMembers(req.body?.group_id)); }
  catch (e) { return error(res, e, e.status || 500); }
});
app.post('/send', async (req, res) => {
  const result = await sendEndpoint(req.body, { context: {
    destination: String(req.body?.phone || req.body?.jid || '').slice(0, 100),
    userAgent: String(req.get('user-agent') || '').slice(0, 160)
  } });
  return res.status(result.status).json(result.body);
});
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
app.post('/v1/tools/:id', async (req, res) => {
  try { return res.json(await handleTool(String(req.params.id), req.body || {})); }
  catch (e) {
    const status = Number(e?.status || 500);
    if (status === 501) return res.status(501).json({ ok: false, error: 'Endpoint não implementado no worker' });
    return error(res, e, status);
  }
});
app.use('/v1/tools', (_req, res) => res.status(501).json({ ok: false, error: 'Endpoint não implementado no worker' }));
app.use(async (e, req, res, _next) => {
  const status = Number(e?.status || (e?.type === 'entity.too.large' ? 413 : 500));
  if (req.path === '/send') {
    const failure = e instanceof Error ? e : new Error(String(e ?? 'Erro sem mensagem'));
    if (!failure.code) failure.code = String(e?.type || (status >= 500 ? 'WORKER_INTERNAL_ERROR' : 'INVALID_REQUEST'));
    if (!failure.details) failure.details = String(failure.stack || failure.message || '');
    console.error('[worker] POST /send middleware', failure);
    await logWorkerError('POST /send middleware', failure, { status, path: req.path });
    return res.status(status).json({
      ok: false,
      error: String(failure.message || 'Falha ao enviar a mensagem pelo worker.'),
      code: String(failure.code),
      ...(failure.details ? { details: String(failure.details).slice(0, 12_000) } : {})
    });
  }
  return error(res, e, status);
});

export { app, formatPairCode, normalizeMediaUrl, normalizeSendDestination, sendDirectMessage, sendEndpoint, logWorkerError, prepare as prepareCampaign, template as renderTemplate, start as startTermuxWorker };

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
const isMain = process.argv[1] && pathToFileURL(path.resolve(process.argv[1])).href === import.meta.url;
if (isMain) start().catch(e => { console.error(String(e.message || e)); process.exitCode = 1; });
