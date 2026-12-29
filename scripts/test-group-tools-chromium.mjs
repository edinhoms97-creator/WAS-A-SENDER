import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const require = createRequire(import.meta.url);
const playwrightRoot = process.env.WAS_PLAYWRIGHT_CORE;
const playwrightModule = playwrightRoot
  ? path.join(playwrightRoot, 'index.js')
  : 'playwright-core';
const { chromium } = require(playwrightModule);
const repoRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const dashboardPath = process.env.WAS_GROUP_TOOLS_DASHBOARD || process.argv[2] || '';
const expectedSkin = (process.env.WAS_GROUP_TOOLS_SKIN || 'grafite-v2').trim().toLowerCase();
const testMode = (process.env.WAS_GROUP_TOOLS_TEST_MODE || 'all').trim().toLowerCase();
const browserPath = process.env.WAS_CHROMIUM_PATH || '';
const chromiumArgs = process.env.WAS_CHROMIUM_ARGS_JSON
  ? JSON.parse(process.env.WAS_CHROMIUM_ARGS_JSON)
  : [];

if (!['grafite-v2', 'cinza-v3'].includes(expectedSkin)) {
  throw new Error(`Skin de teste não suportada: ${expectedSkin}`);
}
if (!['all', 'dashboard'].includes(testMode)) {
  throw new Error(`Modo de teste não suportado: ${testMode}`);
}
if (testMode === 'dashboard' && !dashboardPath) {
  throw new Error('O modo dashboard exige o caminho do Dashboard.html gerado.');
}
const toolIds = ['collector', 'validator', 'filter', 'queue', 'export', 'group-search'];
const expectedTitles = [
  'Coletor de Links de Grupos',
  'Validador de Convites',
  'Filtro por Nicho e DDI',
  'Gerenciador de Fila e Rotação',
  'Exportador para Disparo',
  'Pesquisa de Grupos por Nome'
];
const codeA = 'AAAAAAAAAAAAAAAAAAAAAA';

const launchOptions = { headless: true, args: chromiumArgs };
if (browserPath) launchOptions.executablePath = browserPath;
const browser = await chromium.launch(launchOptions);

try {
  const context = await browser.newContext({
    viewport: dashboardPath ? { width: 1280, height: 900 } : { width: 1440, height: 1500 }
  });
  const page = await context.newPage();
  const pageErrors = [];
  page.on('pageerror', error => pageErrors.push(error.message));

  if (dashboardPath) {
    await page.goto(pathToFileURL(path.resolve(dashboardPath)).href, { waitUntil: 'domcontentloaded', timeout: 20000 });
    const originalRows = [
      [
        { id: 'Box_GetGroupMembers', action: 'GrabGroupMembers' },
        { id: 'Box_ContactListGrabber', action: 'ContactListGrabber' },
        { id: 'Box_GrabActiveGroupMembers', action: 'GrabActiveGroupMembers' },
        { id: 'Box_GrabChatList', action: 'GrabChatList' },
        { id: 'Box_PollReport', action: 'PollReport' }
      ],
      [
        { id: 'Box_GetWhatsAppGroupLinksfromweb', action: 'GetWhatsAppGroupLinksfromweb' },
        { id: 'Box_AutoGroupJoiner', action: 'AutoGroupJoiner' },
        { id: 'Box_BulkAddGroupMembers', action: 'BulkAddGroupMembers' },
        { id: 'Box_GroupFinder', action: 'GroupFinder' },
        { id: 'Box_BulkGroupGenerator', action: 'BulkGroupGenerator' }
      ],
      [
        { id: 'Box_WhatsAppAutoreplyBot', action: 'WhatsAppAutoreplyBot' },
        { id: 'Box_WhatsAppNumberFilter', action: 'WhatsAppNumberFilter' },
        { id: 'Box_WhatsAppWarmer', action: 'WhatsAppWarmer' },
        { id: 'Box_WhatsAppWarmerGroup', action: 'WhatsAppWarmerGroup' },
        { id: 'Box_GoogleContactCSVGenerator', action: 'GoogleContactCSVGenerator' }
      ],
      [
        { id: 'Box_GoogleMagDataExtractor', action: 'GoogleMagDataExtractor' },
        { id: 'Box_WebsiteEmailMobileExtractor', action: 'WebsiteEmailMobileExtractor' },
        { id: 'Box_SocialMediaExtractor', action: 'SocialMediaExtractor' },
        { id: 'Box_GroupLinkVerify', action: 'GroupLinkVerify' },
        { id: 'Box_Scheduler', action: 'Scheduler' }
      ]
    ];
    const originalCards = originalRows.flat();
    await page.waitForFunction(() => document.querySelectorAll('.mainsection .card').length === 20, null, { timeout: 15000 });
    await page.waitForFunction(() => Array.from(document.querySelectorAll('.mainsection .card img')).every(image => image.complete), null, { timeout: 15000 });
    assert.equal(await page.locator('.mainsection .card').count(), 20, 'dashboard principal continua com exatamente 20 cards');
    const dashboardCards = await page.evaluate(expectedCards => {
      const cards = Array.from(document.querySelectorAll('.mainsection .card'));
      return expectedCards.map(expected => {
        const box = document.getElementById(expected.id);
        const card = box && box.querySelector('.card');
        const rect = card ? card.getBoundingClientRect() : null;
        const images = card ? Array.from(card.querySelectorAll('img')) : [];
        const actions = card ? Array.from(card.querySelectorAll('button[data-id]')).filter(button => button.getAttribute('data-id') === expected.action) : [];
        return {
          id: expected.id,
          boxFound: !!box,
          cardIndex: cards.indexOf(card),
          cardClass: !!(card && card.classList.contains('card')),
          x: rect ? Math.round(rect.left) : 0,
          y: rect ? Math.round(rect.top) : 0,
          iconCount: images.length,
          iconSrc: images.length ? images[0].src : '',
          iconLoaded: images.length === 1 && images[0].complete && images[0].naturalWidth > 0,
          actionCount: actions.length
        };
      });
    }, originalCards);
    for (let index = 0; index < dashboardCards.length; index++) {
      const item = dashboardCards[index];
      assert.equal(item.boxFound, true, `id original preservado: ${item.id}`);
      assert.equal(item.cardIndex, index, `ordem do card original preservada: ${item.id}`);
      assert.equal(item.cardClass, true, `estrutura card preservada: ${item.id}`);
      assert.equal(item.iconCount, 1, `um ícone original no card: ${item.id}`);
      assert.ok(item.iconSrc.endsWith(`/images/was-tools/t${index + 1}.png`), `ícone de referência do card ${index + 1}`);
      assert.equal(item.iconLoaded, true, `ícone carregado: ${item.id}`);
      assert.equal(item.actionCount, 1, `ação original preservada: ${item.id}`);
    }
    for (let rowIndex = 0; rowIndex < originalRows.length; rowIndex++) {
      const row = dashboardCards.slice(rowIndex * 5, rowIndex * 5 + 5);
      assert.ok(row.every(item => Math.abs(item.y - row[0].y) <= 3), `linha ${rowIndex + 1} contém cinco cards alinhados`);
      assert.ok(row.every((item, index) => index === 0 || item.x > row[index - 1].x), `ordem horizontal da linha ${rowIndex + 1}`);
      if (rowIndex > 0) assert.ok(row[0].y > dashboardCards[(rowIndex - 1) * 5].y, `linha ${rowIndex + 1} está abaixo da anterior`);
    }
    const scale = await page.evaluate(() => ({ zoom: document.documentElement.style.zoom, label: (document.querySelector('.was-scale-val') || {}).textContent }));
    assert.equal(scale.zoom, '0.95', 'dashboard mantém a escala original de 95%');
    assert.equal((scale.label || '').trim(), '95%', 'controle visual de escala mostra 95%');
  } else {
    await page.setContent('<!doctype html><html lang="pt-BR"><head><meta charset="utf-8"></head><body><main class="mainsection"></main></body></html>');
    await page.addStyleTag({ path: path.join(repoRoot, expectedSkin === 'cinza-v3' ? 'windows/group-invite-tools-cinza-v3.css' : 'windows/group-invite-tools.css') });
    await page.evaluate(skin => document.documentElement.setAttribute('data-was-skin', skin), expectedSkin);
    await page.addScriptTag({ path: path.join(repoRoot, 'windows/group-tools-core.js') });
    await page.addScriptTag({ path: path.join(repoRoot, 'windows/group-invite-tools.js') });
  }

  await page.waitForFunction(() => !!(window.WasGroupTools && document.getElementById('was-group-tools-module')), null, { timeout: 15000 });
  const root = page.locator('#was-group-tools-module');
  assert.equal(await root.getAttribute('data-skin'), expectedSkin, 'módulo sinaliza a skin configurada');
  const expectedBadge = expectedSkin === 'cinza-v3' ? 'CINZA · DESKTOP v3' : 'GRAFITE · DESKTOP v2';
  assert.equal((await root.locator('.wgt-version-badge').textContent()).trim(), expectedBadge, 'selo visual da skin');

  if (testMode === 'dashboard') {
    console.log('PASS Chromium: dashboard preserva 20 cards, 20 ações e ícones originais em 4x5, com escala 95%.');
  } else {
    assert.equal(await page.locator('#wgt-search-link').evaluate(element => getComputedStyle(element).display), 'none', 'o link de pesquisa não aparece até montar uma consulta');
    const cards = page.locator('#was-group-tools-module [data-wgt-tab]');
    assert.equal(await cards.count(), 6, 'a grade possui seis opções');
    assert.deepEqual((await root.locator('.wgt-tool-title').allTextContents()).map(value => value.trim()), expectedTitles);
    const positions = await cards.evaluateAll(elements => elements.map(element => {
      const rect = element.getBoundingClientRect();
      return { x: Math.round(rect.x), y: Math.round(rect.y), width: Math.round(rect.width) };
    }));
    assert.equal(new Set(positions.map(position => position.x)).size, 3, `grade de três colunas; posições: ${JSON.stringify(positions)}`);
    assert.equal(new Set(positions.map(position => position.y)).size, 2, `grade de duas linhas; posições: ${JSON.stringify(positions)}`);
    assert.ok(positions.every(position => position.width > 150), 'cards têm largura utilizável no desktop');

    const expectedCardColor = expectedSkin === 'cinza-v3' ? 'rgb(200, 202, 202)' : 'rgb(39, 39, 44)';
    assert.equal(await page.locator('#wgt-card-collector').evaluate(element => getComputedStyle(element).backgroundColor), expectedCardColor, 'paleta ativa aplicada');

    for (const id of toolIds) {
      await page.locator(`#wgt-card-${id}`).click();
      assert.match(await page.locator(`#wgt-panel-${id}`).getAttribute('class'), /is-active/, `painel ${id} abre pelo card`);
      assert.equal(await page.locator(`#wgt-card-${id}`).getAttribute('aria-selected'), 'true', `card ${id} fica selecionado`);
    }

    await page.locator('#wgt-search-domain').selectOption('www.linkedin.com');
    await page.locator('#wgt-search-keyword').fill('Clube de fotografia');
    await page.locator('#wgt-search-pages').fill('3');
    await page.locator('#was-group-tools-module [data-wgt-action="make-search"]').click();
    let searchStatus = await page.locator('#wgt-search-status').textContent();
    assert.match(searchStatus, /Busca pronta/, 'busca por nome/termo é aceita');
    let searchLink = page.locator('#wgt-search-link');
    let searchUrl = new URL(await searchLink.getAttribute('href'));
    assert.equal(searchUrl.origin + searchUrl.pathname, 'https://www.google.com/search');
    assert.equal(searchUrl.searchParams.get('q'), 'site:www.linkedin.com Clube de fotografia https://chat.whatsapp.com');
    assert.equal(searchUrl.searchParams.get('num'), '10');
    assert.equal(searchUrl.searchParams.get('start'), '0');
    assert.equal(await searchLink.getAttribute('target'), '_self', 'a pesquisa não cria outra janela nem aciona o navegador padrão do Windows');
    assert.match(await searchLink.textContent(), /navegador do app/i, 'a ação deixa claro que a pesquisa usa o navegador integrado');
    assert.equal(await page.locator('#wgt-search-page-number option').count(), 3, 'Search Pages permite escolher o número de páginas solicitado');
    await page.locator('#wgt-search-page-number').selectOption('3');
    searchUrl = new URL(await searchLink.getAttribute('href'));
    assert.equal(searchUrl.searchParams.get('start'), '20', 'a página 3 começa no resultado 21');
    assert.match(await searchLink.textContent(), /página 3/i);

    await page.locator('#wgt-search-custom-domain').fill('https://comunidade.example.com/');
    await page.locator('#wgt-search-pages').fill('2');
    await page.locator('#was-group-tools-module [data-wgt-action="make-search"]').click();
    searchUrl = new URL(await searchLink.getAttribute('href'));
    assert.equal(searchUrl.searchParams.get('q'), 'site:comunidade.example.com Clube de fotografia https://chat.whatsapp.com', 'domínio personalizado substitui o site selecionado');
    assert.equal(searchUrl.searchParams.get('start'), '0');

    await page.locator('#wgt-search-pages').fill('3.5');
    await page.locator('#was-group-tools-module [data-wgt-action="make-search"]').click();
    assert.match(await page.locator('#wgt-search-status').textContent(), /1 a 99 páginas/i, 'páginas fracionárias não são truncadas silenciosamente');
    assert.equal(await searchLink.evaluate(element => getComputedStyle(element).display), 'none', 'busca inválida não deixa link anterior ativo');
    assert.equal(await page.locator('#wgt-search-query-preview').textContent(), '', 'prévia antiga é limpa após erro');
    assert.equal(await page.locator('#wgt-search-page-number').isDisabled(), true, 'paginação fica inativa até montar uma consulta válida');
    await page.locator('#wgt-search-pages').fill('2');
    await page.locator('#was-group-tools-module [data-wgt-action="make-search"]').click();

    await page.locator('#wgt-search-custom-domain').fill('domínio inválido');
    await page.locator('#was-group-tools-module [data-wgt-action="make-search"]').click();
    assert.match(await page.locator('#wgt-search-status').textContent(), /domínio válido/i, 'domínio inválido é recusado localmente');
    assert.equal(await searchLink.evaluate(element => getComputedStyle(element).display), 'none');
    await page.locator('#wgt-search-custom-domain').fill('');
    await page.locator('#wgt-search-keyword').fill('');
    await page.locator('#was-group-tools-module [data-wgt-action="make-search"]').click();
    assert.match(await page.locator('#wgt-search-status').textContent(), /nome do grupo/i, 'termo vazio não cai no padrão irrelevante da extensão');

    await page.locator('#wgt-card-collector').click();
    await page.locator('#wgt-link-source').fill('Google');
    await page.locator('#wgt-link-niche').fill('Esportes');
    await page.locator('#wgt-collect-input').fill(`https://chat.whatsapp.com/${codeA}\nhttps://chat.whatsapp.com/${codeA}`);
    await page.locator('[data-wgt-action="collect-links"]').click();
    let snapshot = await page.evaluate(() => window.WasGroupTools.getSnapshot());
    assert.equal(snapshot.links.length, 1, 'convites duplicados são deduplicados localmente');
    assert.equal(snapshot.links[0].niche, 'Esportes');
    assert.match(await page.locator('#wgt-collector-status').textContent(), /1 duplicado\(s\)/);
    assert.match(await page.locator('#wgt-collector-status').textContent(), /Validade\/atividade não confirmada/);

    await page.locator('#wgt-card-validator').click();
    await page.locator('#wgt-validator-input').fill(`https://chat.whatsapp.com/${codeA}\nformato-ruim`);
    await page.locator('[data-wgt-action="validate-input"]').click();
    assert.match(await page.locator('#wgt-validation-results').textContent(), /formato válido/);
    assert.match(await page.locator('#wgt-validation-results').textContent(), /formato inválido/);
    assert.match(await page.locator('#wgt-validator-status').textContent(), /Nenhuma consulta externa/);

    await page.locator('#wgt-card-filter').click();
    await page.locator('#wgt-import-format').selectOption('csv');
    await page.locator('#wgt-contact-import').fill([
      'numero;nome;consentimento;nicho;ddi',
      '5511999999999;Ana;sim;Esportes;55',
      '5511888887777;Bia;sim;Esportes;55',
      '5511777776666;Caio;pendente;Esportes;55'
    ].join('\n'));
    await page.locator('[data-wgt-action="import-contact-text"]').click();
    await page.locator('#wgt-filter-niche').fill('Esportes');
    await page.locator('#wgt-filter-ddi').fill('55');
    await page.locator('#wgt-only-consented').check();
    await page.locator('[data-wgt-action="apply-filters"]').click();
    let filtered = await page.evaluate(() => window.WasGroupTools.filterContacts({ niche: 'Esportes', ddi: '55', onlyConsented: true }));
    assert.equal(filtered.length, 2, 'filtro por nicho, DDI e opt-in');
    await page.locator('[data-wgt-action="queue-filtered"]').click();
    snapshot = await page.evaluate(() => window.WasGroupTools.getSnapshot());
    assert.equal(snapshot.queue.length, 2, 'somente contatos com opt-in confirmado entram na fila');

    await page.locator('#wgt-card-queue').click();
    await page.locator('#wgt-batch-size').fill('1');
    await page.locator('[data-wgt-action="next-batch"]').click();
    const firstBatch = await page.locator('#wgt-batch-output').inputValue();
    await page.locator('[data-wgt-action="next-batch"]').click();
    const secondBatch = await page.locator('#wgt-batch-output').inputValue();
    assert.equal(firstBatch, '5511999999999');
    assert.equal(secondBatch, '5511888887777');
    assert.notEqual(firstBatch, secondBatch, 'rotação circular não repete item no lote');

    const exports = await page.evaluate(() => ({
      csv: window.WasGroupTools.exportData('csv', 'queue'),
      txt: window.WasGroupTools.exportData('txt', 'queue'),
      json: window.WasGroupTools.exportData('json', 'queue')
    }));
    assert.equal(exports.csv.count, 2);
    assert.equal(exports.txt.count, 2);
    assert.equal(exports.json.count, 2);
    assert.match(exports.csv.text, /numero/);
    assert.match(exports.json.text, /was-backup/);
    await page.locator('[data-wgt-action="complete-batch"]').click();
    snapshot = await page.evaluate(() => window.WasGroupTools.getSnapshot());
    assert.equal(snapshot.queue.length, 1, 'concluir lote tira somente o contato exibido da fila');

    await page.locator('#wgt-card-export').click();
    await page.locator('#wgt-export-source').selectOption('queue');
    await page.locator('[data-wgt-action="export-csv"]').click();
    assert.match(await page.locator('#wgt-export-preview').inputValue(), /numero/);

    await page.locator('#wgt-card-filter').click();
    await page.locator('#wgt-import-format').selectOption('json');
    await page.locator('#wgt-contact-import').fill(JSON.stringify({ contacts: [{ number: '5511666665555', name: 'JSON', consent: true }] }));
    await page.locator('[data-wgt-action="import-contact-text"]').click();
    snapshot = await page.evaluate(() => window.WasGroupTools.getSnapshot());
    assert.ok(snapshot.contacts.some(contact => contact.number === '5511666665555' && contact.name === 'JSON' && contact.consent === true), 'importação JSON funciona pela interface');

    const seriousErrors = pageErrors.filter(message => /wasGroupTools/i.test(message));
    assert.deepEqual(seriousErrors, [], 'nenhum erro JavaScript do módulo no Chromium');
    const dashboardLabel = dashboardPath ? 'dashboard 20 cards/ações em 4x5 + ' : '';
    console.log(`PASS Chromium: ${dashboardLabel}6 cards em 3x2, busca por nome/site/páginas, coleta, validação, filtros, fila circular e exportação (${expectedSkin}).`);
  }
} finally {
  await browser.close();
}
