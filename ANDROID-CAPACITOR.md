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

## Manifest, rede e safe areas

O Manifest declara apenas `INTERNET` e `ACCESS_NETWORK_STATE`, mantém `usesCleartextTraffic="false"` e força retrato. Worker e licença devem usar HTTPS; URLs são configuradas em **Ajustes** no próprio app. Para um teste temporário no emulador Android com worker HTTP no computador host, use `http://10.0.2.2:<porta>`, altere `usesCleartextTraffic` no Manifest e reverta a alteração antes de distribuir. Não habilite cleartext globalmente em produção.

O HTML mantém `viewport-fit=cover` e usa `env(safe-area-inset-*)`; as cores nativas de janela/status/navigation bar usam o grafite `#0B0D0C`, sem verde.

## Integração de worker e licença

O cliente não inclui sessão de WhatsApp nem credenciais de backend. Configure a URL do worker e, se usado, o endpoint de licença em **Ajustes**. As chamadas de campanha/sessão/agendamento esperam um worker próprio, ou o plugin nativo `WasWorker`, com as rotas `/v1/campaigns`, `/v1/schedules`, `/v1/sessions/...`, `/v1/groups/extract` e `/v1/tools/...` usadas pelo HTML. Sem worker configurado, a interface informa que a ação não foi enviada.

O gate local de primeira abertura continua usando `was_lic` e a chave `WAS1`. Sem `licenseEndpoint`, o modo legado offline aplica a validade local de 30 dias após validar o formato da chave; ele não substitui uma validação autoritativa. Configure um serviço de licença antes de distribuir se a autorização precisar ser verificada remotamente.
