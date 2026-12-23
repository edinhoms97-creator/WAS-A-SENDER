# Was a Sender Mobile — Android / Capacitor

## Identidade e estrutura

- Nome exibido: **Was a Sender Mobile**.
- `appId`: `com.wasasender.mobile` (package name Android válido; um appId não pode conter espaços).
- `capacitor.config.json` usa `webDir: "www"` e esquema local HTTPS (`https://localhost`).
- `index.html` na raiz permanece como preview/cópia canônica. `npm run web:copy` sincroniza o conteúdo para `www/index.html` antes de `cap sync`.
- O WebView do Capacitor usa armazenamento persistente normal. `was_lic`, as configurações e o estado da interface ficam no `localStorage` entre fechamentos/reaberturas; limpar dados do app ou desinstalá-lo remove esse armazenamento.

## Requisitos de desenvolvimento

- Node.js 22 ou superior e npm.
- JDK 21 (recomendado para este projeto Capacitor) e Android SDK com a plataforma/build-tools exigidas pelo Android Gradle Plugin gerado.
- Android Studio opcional para edição/emulador; o wrapper Gradle está no projeto `android/`.
- Defina `JAVA_HOME` e `ANDROID_SDK_ROOT` (ou `ANDROID_HOME`) para o JDK e SDK locais.

## Inicializar/sincronizar

A plataforma Android já fica em `android/` após a inicialização. Para recriar a plataforma em um checkout novo, primeiro instale dependências e depois execute `npm run cap:add:android` **somente se `android/` ainda não existir**.

```sh
npm ci
npm run cap:sync
```

`cap:sync` copia novamente o preview canônico para `www/index.html` e roda `cap sync android`.

## APK de debug

```sh
npm ci
npm run android:debug
```

Equivalente direto, após atualizar os assets:

```sh
npm run web:copy
npx cap sync android
cd android
./gradlew assembleDebug
```

Saída padrão: `android/app/build/outputs/apk/debug/app-debug.apk`.

Para instalar em um aparelho conectado com ADB: `adb install -r android/app/build/outputs/apk/debug/app-debug.apk`.

## Build no GitHub Actions e downloads

O workflow `.github/workflows/android-apk.yml` compila em runner hospedado com Temurin JDK 21 e Android SDK 36, valida os hashes/manifest/gate e publica `Was-a-Sender-Mobile-debug` como artifact do Actions por 30 dias. Depois que o workflow estiver no GitHub, para disparar manualmente na branch desta tarefa:

```sh
gh workflow run android-apk.yml --ref arena/f7f0ef3b-was-a-sender
gh run list --workflow android-apk.yml --limit 5
# Baixe usando o ID do run concluído:
gh run download <RUN_ID> --name Was-a-Sender-Mobile-debug
```

Para criar/atualizar um GitHub Release e anexar o APK ao mesmo tempo, informe uma tag:

```sh
gh workflow run android-apk.yml --ref arena/f7f0ef3b-was-a-sender -f release_tag=was-mobile-v1.0.0
```

O resumo do run imprime a URL direta `https://github.com/<owner>/<repo>/releases/download/<tag>/app-debug.apk`; ela funciona sem login se o repositório for público. O artifact do Actions é o download autenticado, com retenção de 30 dias.

## Release e assinatura

`npm run android:release` chama `assembleRelease`; sem configuração de assinatura, o Gradle pode produzir um APK release não assinado, que não é distribuível. Para assinar:

1. Crie um keystore privado fora do Git, por exemplo com `keytool -genkeypair -v -keystore "$HOME/was-a-sender-mobile-release.jks" -alias was-a-sender-mobile -keyalg RSA -keysize 2048 -validity 10000`.
2. Copie `android/keystore.properties.example` para `android/keystore.properties` (ignorado pelo Git) e preencha `storeFile`, `storePassword`, `keyAlias` e `keyPassword`. O Gradle aplica essa configuração somente ao build `release`. Nunca grave o keystore, senhas, tokens administrativos, chaves S3 ou segredos de backend no `www/`, no HTML ou em arquivos versionados.
3. Gere e confira o artefato: `npm run android:release`; com keystore configurado, a saída é `android/app/build/outputs/apk/release/app-release.apk`. Sem assinatura, o Gradle pode deixar `app-release-unsigned.apk` no mesmo diretório. Proteja e faça backup do keystore; updates Android precisam da mesma chave.

## Manifest, HTTP local e safe areas

O Manifest mantém somente `INTERNET` e `ACCESS_NETWORK_STATE` e aceita HTTP para o worker local sem exigir domínio, TLS pago ou proxy HTTPS. `capacitor.config.json` também permite cleartext e mixed content para que o WebView `https://localhost` consiga consultar `http://127.0.0.1:3000`. A tela de Ajustes valida os endereços: `http://` só é aceito para loopback, host `.local`, emulador (`10.0.2.2`/`10.0.3.2`) ou IPv4 privado; endereços externos devem usar HTTPS.

Android usa `@xml/network_security_config` com os hosts comuns explícitos e cleartext habilitado na política base para acomodar IP privado dinâmico na LAN. Como o Android não oferece uma regra XML genérica por faixa IPv4 privada, mantenha a validação do app e use o token ao expor o worker na rede. Não encaminhe a porta 3000 à Internet; em redes compartilhadas, prefira HTTPS. O token é a proteção de acesso; CORS não substitui autenticação. `allowMixedContent` é uma permissão ampla do WebView necessária para o fetch local; o app não deve carregar HTML remoto não confiável.

A URL padrão de Termux no próprio telefone é `http://127.0.0.1:3000`. Para um emulador usando worker no computador host, `http://10.0.2.2:3000`. Para outro telefone na mesma Wi-Fi, use o IPv4 privado do computador (ex.: `http://192.168.1.20:3000`) e token. No app: **Ajustes → Serviço de worker → Testar conexão** valida `GET /session/status`.

O HTML mantém `viewport-fit=cover` e `env(safe-area-inset-*)`; cores nativas permanecem grafite `#0B0D0C`, preto, cinza e prata, sem verde.

## Worker Node local (PC ou Termux)

O worker completo fica em `worker/` e exige Node.js `>=20.12`. A sessão Baileys persiste em `worker/auth_info/` (diretório ignorado pelo Git); agendas locais em `worker/schedules.json` também são ignoradas. Para executar no próprio computador:

```sh
cd worker
npm ci
npm test
npm start
```

Por padrão escuta apenas `127.0.0.1:3000` e não precisa de token nesse modo. Para receber conexões de um Android pela LAN, permita somente a porta 3000 na rede privada, escolha `HOST=0.0.0.0` e defina um token forte antes de iniciar:

```sh
cd worker
export WORKER_TOKEN="$(node -e 'console.log(require("node:crypto").randomBytes(24).toString("hex"))')"
printf 'Copie este token para Ajustes no app: %s\n' "$WORKER_TOKEN"
HOST=0.0.0.0 npm start
```

A interface envia esse valor como `Authorization: Bearer …`. `ALLOWED_ORIGINS` permite origens externas adicionais separadas por vírgula; o worker também aceita origens locais/privadas para uso na rede. CORS não é controle de acesso: mantenha `WORKER_TOKEN` ao escutar fora do loopback. O serviço oferece pareamento numérico `XXXX-XXXX`, persistência/reconexão, status e desconexão; `/groups`; campanhas com consentimento explícito, limite local de 25 destinatários, rotação, variáveis, enquetes, anexos até 15 MB e cadência; pausa/parada/status e agendamentos locais. As 20 ferramentas continuam no catálogo e chamam `/v1/tools/:id`; o worker principal implementa as ações autorizadas disponíveis e devolve `501` explícito às que exigem integração adicional, sem simular execução. A versão Termux standalone inclui a rota de grupos (`e1`) e responde `501` nas demais ferramentas que não implementa.

## Instalação copiável no Termux

O bloco abaixo mantém o worker isolado em `$HOME/was-worker`, nunca em `/sdcard`/`~/storage/shared`. `termux-setup-storage` é incluído para configurar permissões solicitadas por Termux, mas os arquivos do worker continuam no `$HOME`. O `index.js` do heredoc é a versão Termux independente, com as mesmas rotas de sessão, grupos, campanhas, pausa/parada e agendas usadas pelo app.

> No Termux, copie o bloco inteiro. Para inicialização automática depois de reiniciar o telefone, instale e abra **Termux:Boot** uma vez; o bloco cria um script de boot opcional. Mantenha o Termux sem otimização de bateria se o Android estiver encerrando o processo.

```sh
set -eu
termux-setup-storage
pkg update -y
pkg install -y nodejs-lts curl python
node --version
npm --version
node -e 'const [a,b]=process.versions.node.split(".").map(Number); if (a < 20 || (a === 20 && b < 12)) { console.error("Node.js 20.12 ou superior é necessário"); process.exit(1) }'
mkdir -p "$HOME/was-worker"
cd "$HOME/was-worker"
cat > package.json <<'PACKAGE_JSON'
{
  "name": "was-a-sender-worker-termux",
  "version": "1.0.0",
  "private": true,
  "type": "module",
  "engines": { "node": ">=20.12.0" },
  "scripts": { "start": "node index.js" },
  "dependencies": {
    "@whiskeysockets/baileys": "7.3.0",
    "cors": "2.8.6",
    "express": "5.3.0",
    "pino": "9.6.0"
  }
}
PACKAGE_JSON
cat > index.js <<'WORKER_JS'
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
WORKER_JS
npm install
termux-wake-lock
if [ -f worker.pid ] && kill -0 "$(cat worker.pid)" 2>/dev/null; then
  echo "Worker já está em execução (PID $(cat worker.pid))."
else
  nohup npm start > "$HOME/was-worker/worker.log" 2>&1 < /dev/null &
  echo "$!" > "$HOME/was-worker/worker.pid"
fi
sleep 3
curl --fail --silent --show-error http://127.0.0.1:3000/healthz
printf '\n'
curl --fail --silent --show-error http://127.0.0.1:3000/session/status
printf '\n'

# Opcional: após instalar/abrir Termux:Boot, inicia o worker depois de reiniciar o telefone.
mkdir -p "$HOME/.termux/boot"
cat > "$HOME/.termux/boot/was-worker" <<'BOOT_SCRIPT'
#!/data/data/com.termux/files/usr/bin/sh
termux-wake-lock
cd "$HOME/was-worker"
exec npm start >> "$HOME/was-worker/worker.log" 2>&1
BOOT_SCRIPT
chmod 700 "$HOME/.termux/boot/was-worker"

# Hashes do worker (não inclua auth_info; contém credenciais da sessão).
sha256sum "$HOME/was-worker/package.json" "$HOME/was-worker/index.js"

# Sincronização/hash do app: execute na raiz do checkout se ele estiver neste Termux.
if [ -d "$HOME/WAS-A-SENDER" ]; then
  cd "$HOME/WAS-A-SENDER"
  npm ci
  npm run cap:sync
  python3 scripts/verify-android-package.py
  sha256sum index.html www/index.html android/app/src/main/assets/public/index.html \
    vendor/xlsx.full.min.js www/vendor/xlsx.full.min.js android/app/src/main/assets/public/vendor/xlsx.full.min.js \
    vendor/fflate.umd.js www/vendor/fflate.umd.js android/app/src/main/assets/public/vendor/fflate.umd.js
else
  echo "Checkout não encontrado em $HOME/WAS-A-SENDER; rode npm run cap:sync, verify-android-package.py e sha256sum na raiz do checkout, fora de /sdcard."
fi
```

## Integração do worker, dados e licença

No app, salve `http://127.0.0.1:3000` para Termux no mesmo aparelho; toque no atalho para preencher e em **Testar conexão**. Para um PC na LAN, configure `http://IP_PRIVADO_DO_PC:3000`, copie o `WORKER_TOKEN` do terminal para Ajustes e confirme que o firewall permite a porta somente na rede privada. O worker requer consentimento explícito em cada campanha e não inicia envios sem sessão pareada.

Rotas usadas pela UI: `GET /session/status`, `POST /pair-code`, `POST /session/disconnect`, `POST /campaigns/start`, `GET /campaigns/status` e `/v1/campaigns/:id`, `POST /campaigns/pause`, `POST /campaigns/stop`, `POST /v1/groups/extract`, `/v1/schedules` e `/v1/tools/:id`. A autenticação de rede usa token Bearer; não exponha esse segredo no HTML, APK, backup ou URL.

O gate inicial segue usando `was_lic`/`WAS1`. Sem `licenseEndpoint`, o modo legado offline mantém a validade local de 30 dias e não equivale a validação autoritativa. Configure um endpoint de licença separado se precisar conferir a chave remotamente; não é necessário para executar o worker local.

Parser de `.xlsx`/`.xls` é SheetJS offline local, CSV/TXT aceita `;`, `,` e tabulação, e o leitor/escritor ZIP local mantém `.wasmsg` compatível com o formato desktop (mensagem única v1 e múltiplas v2, incluindo anexos). Licenças dos bundles estão em `vendor/`; não há CDN para esses formatos.
