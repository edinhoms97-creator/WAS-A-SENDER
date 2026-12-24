# Worker local do Termux

`termux-index.js` é o arquivo completo de entrada compatível com `~/was-worker/index.js`. Ele mantém o socket Baileys e a pasta `auth_info` no processo Node do Termux; o WebView conversa somente por HTTP.

## Instalação/atualização

1. Faça backup do worker existente e substitua `~/was-worker/index.js` pelo conteúdo de [`termux-index.js`](./termux-index.js). Preserve `package.json`, `package-lock.json` e a pasta `auth_info` já existente.
2. No Termux, inicie o worker local:

   ```sh
   cd ~/was-worker
   HOST=127.0.0.1 PORT=3000 node index.js
   ```

3. No Was a Sender Mobile, copie o comando de pareamento, volte ao Termux e cole-o. A saída mostra o JSON do worker e a linha `HTTP <status>` (o token salvo no app é incluído quando configurado). A resposta contém o código alfanumérico do WhatsApp; conclua o vínculo em **WhatsApp → Aparelhos conectados → Conectar um aparelho → Conectar com número de telefone**. O app consulta `GET /session/status` a cada 2,5 s por até 90 s e marca a conta como pareada quando o worker reportar `connected`.

O worker exige Node.js 20.12 ou superior. O `worker/package.json` deste repositório já declara `"type": "module"` e os módulos necessários (`express`, `cors`, `pino` e `@whiskeysockets/baileys`); preserve esse campo no `~/was-worker/package.json` para evitar `MODULE_TYPELESS_PACKAGE_JSON`. Não exponha a porta 3000 à Internet. Para acesso pela LAN, configure `WORKER_TOKEN` e use somente uma rede privada confiável. Falhas de envio e erros de pareamento durante a comunicação com o WhatsApp são gravados em `~/was-worker/worker.log` com stack, código e contexto; o arquivo é criado com permissão restrita.

## Testar envio direto no Termux

Este comando envia uma mensagem real. Troque o telefone por um destinatário que autorizou o teste:

```sh
curl -i -X POST http://127.0.0.1:3000/send \
  -H 'Content-Type: application/json' \
  -d '{"phone":"5511999999999","message":"Teste enviado pelo worker"}'
```

Se o worker estiver configurado com `WORKER_TOKEN`, acrescente `-H "Authorization: Bearer $WORKER_TOKEN"`.

Em seguida, confira a causa completa no log local:

```sh
tail -n 30 ~/was-worker/worker.log
```

O endpoint responde `{"ok":true,"messageId":"..."}` quando Baileys confirma o envio ou `{"ok":false,"error":"...","code":"...","details":"..."}` com status HTTP não-2xx quando falha. `mediaUrl` opcional deve ser uma URL HTTPS pública; `poll` opcional recebe `{"question":"...","options":["...","..."]}`.

## Testar as rotas das ferramentas

Depois de iniciar o worker, rode as chamadas abaixo. `e2`, `e4` e `g4` consultam os dados da sessão conectada; `e3` ilustra o `501` explícito para um recurso que não pode ser fornecido. Troque o `group_id` pelo JID de um grupo em que a sessão participa para `e1`. Se `WORKER_TOKEN` estiver configurado, inclua `-H "Authorization: Bearer $WORKER_TOKEN"` em cada chamada `curl`:

```sh
curl -sS -i -X POST http://127.0.0.1:3000/v1/tools/e1 \
  -H 'Content-Type: application/json' \
  -d '{"group_id":"120363000000000000@g.us"}'

for id in e2 e4 g4 e3; do
  curl -sS -i -X POST "http://127.0.0.1:3000/v1/tools/$id" \
    -H 'Content-Type: application/json' -d '{}'
done
```

Também existem `GET /v1/groups`, `GET /v1/contacts` e `GET /v1/conversations`. Erros de ferramenta retornam JSON `error`/`code` e HTTP `4xx`/`501`; a UI mostra esses valores no modal e os salva em Ajustes/Automação.
