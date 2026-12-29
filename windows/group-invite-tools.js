/*
 * WAS A SENDER — módulo local de links e listas (Grafite v2).
 * UI ES5 isolada do catálogo legado; buscas são roteadas pelo app ao Chromium integrado.
 */
(function (window, document, core) {
  "use strict";
  if (!window || !document || !core || document.getElementById("was-group-tools-module")) return;

  var STORAGE_KEY = "was_group_tools_v1";
  var MAX_CONTACTS = 10000;
  var MAX_FILE_BYTES = 5 * 1024 * 1024;
  var TOOL_DEFS = [
    { id: "collector", title: "Coletor de Links de Grupos", description: "Extraia e organize links colados de páginas ou resultados de busca.", countId: "wgt-count-links" },
    { id: "validator", title: "Validador de Convites", description: "Confira domínio e formato do código; não consulta nem entra nos grupos.", countId: "wgt-count-valid" },
    { id: "filter", title: "Filtro por Nicho e DDI", description: "Importe uma lista e filtre por nicho, DDI e consentimento.", countId: "wgt-count-contacts" },
    { id: "queue", title: "Gerenciador de Fila e Rotação", description: "Organize lotes locais para revisão; esta ferramenta não dispara mensagens.", countId: "wgt-count-queue" },
    { id: "export", title: "Exportador para Disparo", description: "Exporte os contatos com opt-in confirmado em CSV, TXT ou JSON.", countId: "wgt-count-export" },
    { id: "group-search", title: "Pesquisa de Grupos por Nome", description: "Pesquise páginas públicas por site, nome do grupo e número de páginas.", countId: "wgt-count-search" }
  ];

  function emptyState() {
    return { version: 1, links: [], contacts: [], queue: [], cursor: 0, lastBatch: [], logs: [] };
  }

  function copyArray(value) {
    return Object.prototype.toString.call(value) === "[object Array]" ? value.slice(0) : [];
  }

  function loadState() {
    try {
      var raw = window.localStorage ? window.localStorage.getItem(STORAGE_KEY) : "";
      if (!raw) return emptyState();
      var saved = JSON.parse(raw);
      if (!saved || saved.version !== 1) return emptyState();
      var rawLinks = copyArray(saved.links);
      var rawContacts = copyArray(saved.contacts);
      var links = [];
      var contacts = [];
      var i;
      for (i = 0; i < rawLinks.length && links.length < MAX_CONTACTS * 5; i++) {
        var link = rawLinks[i];
        if (!link || typeof link !== "object" || !text(link.code) || !text(link.url)) continue;
        links.push({
          id: text(link.id || "link-local-" + i),
          code: text(link.code),
          url: text(link.url),
          source: text(link.source || "Colagem manual"),
          niche: text(link.niche),
          status: text(link.status || "Formato válido · ativo não confirmado")
        });
      }
      for (i = 0; i < rawContacts.length && contacts.length < MAX_CONTACTS; i++) {
        var contact = rawContacts[i];
        if (!contact || typeof contact !== "object") continue;
        var phone = core.digitsOnly(contact.number);
        if (phone.length < 8 || phone.length > 15) continue;
        var consent = contact.consent === true ? true : (contact.consent === false ? false : null);
        contacts.push({
          id: text(contact.id || "contact-local-" + i),
          number: phone,
          name: text(contact.name || "Sem nome"),
          niche: text(contact.niche),
          ddi: core.digitsOnly(contact.ddi),
          consent: consent
        });
      }
      var validIds = Object.create(null);
      for (i = 0; i < contacts.length; i++) validIds[contacts[i].id] = true;
      var savedQueue = copyArray(saved.queue);
      var queue = [];
      for (i = 0; i < savedQueue.length; i++) {
        var queueId = text(savedQueue[i]);
        if (validIds[queueId] && queue.indexOf(queueId) === -1) queue.push(queueId);
      }
      var savedBatch = copyArray(saved.lastBatch);
      var lastBatch = [];
      for (i = 0; i < savedBatch.length; i++) if (queue.indexOf(text(savedBatch[i])) !== -1) lastBatch.push(text(savedBatch[i]));
      var savedLogs = copyArray(saved.logs);
      var logs = [];
      for (i = Math.max(0, savedLogs.length - 20); i < savedLogs.length; i++) {
        if (savedLogs[i] && typeof savedLogs[i] === "object") logs.push({ time: text(savedLogs[i].time), message: text(savedLogs[i].message).slice(0, 220) });
      }
      return {
        version: 1,
        links: links,
        contacts: contacts,
        queue: queue,
        cursor: parseInt(saved.cursor, 10) || 0,
        lastBatch: lastBatch,
        logs: logs
      };
    } catch (error) {
      return emptyState();
    }
  }

  var state = loadState();
  var root = null;
  var activeTool = "collector";
  var storageAvailable = true;
  var lastFiltered = [];

  function text(value) {
    return value === null || value === undefined ? "" : String(value);
  }

  function escapeHtml(value) {
    return text(value).replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;").replace(/'/g, "&#39;");
  }

  function byId(id) {
    return document.getElementById(id);
  }

  function inputValue(id) {
    var element = byId(id);
    return element ? text(element.value) : "";
  }

  function setText(id, value) {
    var element = byId(id);
    if (element) element.textContent = text(value);
  }

  function hasClass(element, name) {
    return element && (" " + element.className + " ").indexOf(" " + name + " ") !== -1;
  }

  function addClass(element, name) {
    if (element && !hasClass(element, name)) element.className = (element.className ? element.className + " " : "") + name;
  }

  function removeClass(element, name) {
    if (!element) return;
    element.className = (" " + element.className + " ").replace(" " + name + " ", " ").replace(/^\s+|\s+$/g, "").replace(/\s+/g, " ");
  }

  function stampTime() {
    var date = new Date();
    var hh = date.getHours();
    var mm = date.getMinutes();
    var ss = date.getSeconds();
    return (hh < 10 ? "0" : "") + hh + ":" + (mm < 10 ? "0" : "") + mm + ":" + (ss < 10 ? "0" : "") + ss;
  }

  function updateStorageNotice() {
    var notice = byId("wgt-storage-notice");
    if (notice) {
      notice.textContent = storageAvailable
        ? "Dados salvos localmente neste computador. Nenhum convite ou contato é enviado para um servidor por estas ferramentas."
        : "Armazenamento local indisponível: os dados ficam apenas nesta sessão. Exporte uma cópia antes de fechar.";
      notice.className = "wgt-storage-notice" + (storageAvailable ? "" : " is-warning");
    }
  }

  function persist() {
    try {
      if (!window.localStorage) throw new Error("localStorage indisponível");
      window.localStorage.setItem(STORAGE_KEY, JSON.stringify(state));
      storageAvailable = true;
    } catch (error) {
      storageAvailable = false;
    }
    updateStorageNotice();
  }

  function renderLogs() {
    var target = byId("wgt-activity-log");
    if (!target) return;
    if (!state.logs.length) {
      target.textContent = "Ainda não há operações registradas.";
      target.className = "wgt-log-list is-empty";
      return;
    }
    var lines = [];
    var start = Math.max(0, state.logs.length - 12);
    var i;
    for (i = start; i < state.logs.length; i++) lines.push(state.logs[i].time + "  " + state.logs[i].message);
    target.textContent = lines.join("\r\n");
    target.className = "wgt-log-list";
  }

  function log(message) {
    state.logs.push({ time: stampTime(), message: text(message).slice(0, 220) });
    if (state.logs.length > 20) state.logs.shift();
    renderLogs();
    persist();
  }

  function status(id, message, kind) {
    var element = byId(id);
    if (!element) return;
    element.textContent = text(message);
    element.className = "wgt-status" + (kind ? " is-" + kind : "");
  }

  function findContactById(id) {
    var i;
    for (i = 0; i < state.contacts.length; i++) {
      if (text(state.contacts[i].id) === text(id)) return state.contacts[i];
    }
    return null;
  }

  function findContactIndexByNumber(number) {
    var key = core.digitsOnly(number);
    var i;
    for (i = 0; i < state.contacts.length; i++) {
      if (core.digitsOnly(state.contacts[i].number) === key) return i;
    }
    return -1;
  }

  function updateCounts() {
    setText("wgt-count-links", state.links.length + " links");
    setText("wgt-count-valid", state.links.length + " salvos");
    setText("wgt-count-contacts", state.contacts.length + " registros");
    setText("wgt-count-queue", state.queue.length + " na fila");
    var eligible = 0;
    var i;
    for (i = 0; i < state.queue.length; i++) {
      var contact = findContactById(state.queue[i]);
      if (contact && contact.consent === true) eligible++;
    }
    setText("wgt-count-export", eligible + " com opt-in");
  }

  function renderLinks() {
    var target = byId("wgt-link-list");
    if (!target) return;
    if (!state.links.length) {
      target.innerHTML = '<div class="wgt-empty">Nenhum link coletado ainda. Cole texto de uma página ou resultado de busca acima.</div>';
      return;
    }
    var html = '<div class="wgt-table-scroll"><table class="wgt-table"><thead><tr><th>CONVITE</th><th>NICHO</th><th>FONTE</th><th>STATUS</th></tr></thead><tbody>';
    var limit = Math.min(state.links.length, 100);
    var i;
    for (i = 0; i < limit; i++) {
      var item = state.links[i];
      html += "<tr><td>" + escapeHtml(item.url) + "</td><td>" + escapeHtml(item.niche || "—") + "</td><td>" + escapeHtml(item.source || "Colagem manual") + "</td><td>" + escapeHtml(item.status || "Formato válido · ativo não confirmado") + "</td></tr>";
    }
    html += "</tbody></table></div>";
    if (state.links.length > limit) html += '<div class="wgt-mini-note">Exibindo ' + limit + " de " + state.links.length + " links. A lista completa permanece salva localmente.</div>";
    target.innerHTML = html;
  }

  function consentLabel(value) {
    if (value === true) return "Confirmado";
    if (value === false) return "Recusado";
    return "Pendente";
  }

  function renderContacts(records) {
    var target = byId("wgt-contact-results");
    var summary = byId("wgt-filter-summary");
    if (!target) return;
    var rows = records || [];
    lastFiltered = rows.slice(0);
    if (summary) summary.textContent = rows.length + " resultado(s) de " + state.contacts.length + " registro(s). A fila aceita somente opt-in confirmado.";
    if (!rows.length) {
      target.innerHTML = '<div class="wgt-empty">Nenhum contato corresponde aos filtros. Importe uma lista CSV, TXT ou JSON e ajuste nicho/DDI.</div>';
      return;
    }
    var html = '<div class="wgt-table-scroll"><table class="wgt-table"><thead><tr><th>NÚMERO</th><th>NOME</th><th>NICHO</th><th>DDI</th><th>CONSENTIMENTO</th></tr></thead><tbody>';
    var limit = Math.min(rows.length, 100);
    var i;
    for (i = 0; i < limit; i++) {
      var item = rows[i];
      var selected = item.consent === true ? "yes" : (item.consent === false ? "no" : "unknown");
      html += "<tr><td>" + escapeHtml(item.number) + "</td><td>" + escapeHtml(item.name || "Sem nome") + "</td><td>" + escapeHtml(item.niche || "—") + "</td><td>" + escapeHtml(item.ddi || "—") + "</td><td><select class=\"wgt-consent-select\" aria-label=\"Consentimento de " + escapeHtml(item.number) + "\" data-wgt-consent-id=\"" + escapeHtml(item.id) + "\"><option value=\"unknown\"" + (selected === "unknown" ? " selected=\"selected\"" : "") + ">Pendente</option><option value=\"yes\"" + (selected === "yes" ? " selected=\"selected\"" : "") + ">Confirmado</option><option value=\"no\"" + (selected === "no" ? " selected=\"selected\"" : "") + ">Recusado</option></select></td></tr>";
    }
    html += "</tbody></table></div>";
    if (rows.length > limit) html += '<div class="wgt-mini-note">Exibindo ' + limit + " de " + rows.length + " contatos. Para exportar, use a fila e mantenha apenas opt-in confirmado.</div>";
    target.innerHTML = html;
  }

  function renderValidator(result) {
    var target = byId("wgt-validation-results");
    if (!target) return;
    var rows = result && result.rows ? result.rows : [];
    if (!rows.length) {
      target.textContent = "Nenhum convite para validar.";
      target.className = "wgt-validation-results is-empty";
      return;
    }
    var lines = [];
    var i;
    for (i = 0; i < rows.length; i++) {
      lines.push(rows[i].status + "  " + (rows[i].url || rows[i].raw));
    }
    target.textContent = lines.join("\r\n");
    target.className = "wgt-validation-results";
  }

  function currentFilters() {
    var checkbox = byId("wgt-only-consented");
    return {
      niche: inputValue("wgt-filter-niche"),
      ddi: inputValue("wgt-filter-ddi"),
      onlyConsented: !!(checkbox && checkbox.checked)
    };
  }

  function currentFilteredForQueue() {
    var options = currentFilters();
    options.onlyConsented = false;
    return core.filterContacts(state.contacts, options);
  }

  function renderBatch(records) {
    var output = byId("wgt-batch-output");
    if (!output) return;
    var lines = [];
    var i;
    for (i = 0; i < records.length; i++) lines.push(records[i].number);
    output.value = lines.join("\r\n");
    setText("wgt-batch-count", records.length + " contato(s) no lote atual.");
  }

  function renderQueueSummary() {
    var target = byId("wgt-queue-summary");
    if (!target) return;
    var ready = 0;
    var i;
    for (i = 0; i < state.queue.length; i++) {
      var item = findContactById(state.queue[i]);
      if (item && item.consent === true) ready++;
    }
    target.textContent = state.queue.length + " registro(s) na fila; " + ready + " com opt-in confirmado. A rotação é local e não envia mensagens.";
  }

  function renderAll() {
    if (!root) return;
    renderLinks();
    renderContacts(lastFiltered.length ? lastFiltered : state.contacts);
    renderQueueSummary();
    renderLogs();
    updateCounts();
    updateStorageNotice();
  }

  function addInviteRecords(textValue, source, niche) {
    var found = core.extractInviteLinks(textValue);
    var seen = Object.create(null);
    var i;
    for (i = 0; i < state.links.length; i++) seen[state.links[i].code] = true;
    var added = 0;
    var duplicates = 0;
    var cleanSource = text(source).replace(/^\s+|\s+$/g, "").slice(0, 160) || "Colagem manual";
    var cleanNiche = text(niche).replace(/^\s+|\s+$/g, "").slice(0, 80);
    for (i = 0; i < found.length; i++) {
      if (seen[found[i].code]) {
        duplicates++;
        continue;
      }
      seen[found[i].code] = true;
      state.links.push({
        id: "link-" + new Date().getTime() + "-" + i + "-" + Math.floor(Math.random() * 100000),
        code: found[i].code,
        url: found[i].url,
        source: cleanSource,
        niche: cleanNiche,
        status: "Formato válido · ativo não confirmado"
      });
      added++;
    }
    persist();
    updateCounts();
    renderLinks();
    return { found: found.length, added: added, duplicates: duplicates, total: state.links.length };
  }

  function addContacts(parsed) {
    var incoming = parsed && parsed.contacts ? parsed.contacts : [];
    var added = 0;
    var duplicates = parsed ? (parseInt(parsed.duplicates, 10) || 0) : 0;
    var skipped = parsed ? (parseInt(parsed.skipped, 10) || 0) : 0;
    var i;
    for (i = 0; i < incoming.length; i++) {
      var item = incoming[i];
      var existingIndex = findContactIndexByNumber(item.number);
      if (existingIndex !== -1) {
        var existing = state.contacts[existingIndex];
        if ((!existing.name || existing.name === "Sem nome") && item.name && item.name !== "Sem nome") existing.name = item.name;
        if (!existing.niche && item.niche) existing.niche = item.niche;
        if (!existing.ddi && item.ddi) existing.ddi = item.ddi;
        if (existing.consent === null && item.consent !== null) existing.consent = item.consent;
        duplicates++;
      } else if (state.contacts.length < MAX_CONTACTS) {
        state.contacts.push(item);
        added++;
      } else {
        skipped++;
      }
    }
    persist();
    updateCounts();
    renderContacts(core.filterContacts(state.contacts, currentFilters()));
    return { added: added, duplicates: duplicates, skipped: skipped, total: state.contacts.length };
  }

  function recordsFromQueue() {
    var result = [];
    var i;
    for (i = 0; i < state.queue.length; i++) {
      var item = findContactById(state.queue[i]);
      if (item && item.consent === true) result.push(item);
    }
    return result;
  }

  function exportRecords(source) {
    var list;
    if (source === "filtered") {
      list = core.filterContacts(state.contacts, currentFilters());
    } else {
      list = recordsFromQueue();
    }
    var result = [];
    var excluded = 0;
    var i;
    for (i = 0; i < list.length; i++) {
      if (list[i].consent === true) result.push(list[i]);
      else excluded++;
    }
    return { records: result, excluded: excluded, sourceCount: list.length };
  }

  function setOpenTool(id) {
    var valid = false;
    var i;
    for (i = 0; i < TOOL_DEFS.length; i++) if (TOOL_DEFS[i].id === id) valid = true;
    if (!valid) return false;
    activeTool = id;
    for (i = 0; i < TOOL_DEFS.length; i++) {
      var tab = byId("wgt-card-" + TOOL_DEFS[i].id);
      var panel = byId("wgt-panel-" + TOOL_DEFS[i].id);
      if (tab) {
        if (TOOL_DEFS[i].id === id) addClass(tab, "is-active");
        else removeClass(tab, "is-active");
      }
      if (panel) {
        if (TOOL_DEFS[i].id === id) addClass(panel, "is-active");
        else removeClass(panel, "is-active");
      }
    }
    return true;
  }

  function updateGroupSearchLink() {
    if (!root || !root._wgtSearchOptions) return false;
    var options = root._wgtSearchOptions;
    var page = parseInt(inputValue("wgt-search-page-number"), 10) || 1;
    var link = byId("wgt-search-link");
    if (!link) return false;
    try {
      link.href = core.buildGroupSearchUrl(options.domain, options.term, page);
    } catch (error) {
      addClass(link, "is-hidden");
      status("wgt-search-status", error.message || "Não foi possível montar a página de pesquisa.", "error");
      return false;
    }
    removeClass(link, "is-hidden");
    link.textContent = "Abrir página " + page + " no navegador do app";
    link.setAttribute("aria-label", "Abrir página " + page + " da consulta do Google no navegador Chromium integrado do app: " + options.query);
    return true;
  }

  function buildSearch() {
    var selectedDomain = inputValue("wgt-search-domain");
    var customDomain = inputValue("wgt-search-custom-domain").replace(/^\s+|\s+$/g, "");
    var domain = core.normalizeSearchDomain(customDomain || selectedDomain);
    var term = core.normalizeSearchTerm(inputValue("wgt-search-keyword"));
    var pagesText = inputValue("wgt-search-pages").replace(/^\s+|\s+$/g, "");
    var pages = /^\d+$/.test(pagesText) ? parseInt(pagesText, 10) : NaN;
    var query;
    try {
      query = core.buildGroupSearchQuery(domain, term);
      if (isNaN(pages) || pages < 1 || pages > 99) throw new Error("Escolha de 1 a 99 páginas de resultados.");
      core.buildGroupSearchUrl(domain, term, pages);
    } catch (error) {
      root._wgtSearchOptions = null;
      var oldLink = byId("wgt-search-link");
      if (oldLink) addClass(oldLink, "is-hidden");
      setText("wgt-search-query-preview", "");
      setText("wgt-count-search", "0 pesquisas");
      var oldPageSelect = byId("wgt-search-page-number");
      if (oldPageSelect) {
        oldPageSelect.options.length = 0;
        var firstPage = document.createElement("option");
        firstPage.value = "1";
        firstPage.text = "Página 1";
        oldPageSelect.appendChild(firstPage);
        oldPageSelect.value = "1";
        oldPageSelect.disabled = true;
      }
      status("wgt-search-status", error.message || "Confira o site, o nome do grupo e o número de páginas.", "error");
      return false;
    }
    var pageSelect = byId("wgt-search-page-number");
    if (pageSelect) {
      pageSelect.options.length = 0;
      var i;
      for (i = 1; i <= pages; i++) {
        var option = document.createElement("option");
        option.value = String(i);
        option.text = "Página " + i;
        pageSelect.appendChild(option);
      }
      pageSelect.value = "1";
      pageSelect.disabled = false;
    }
    root._wgtSearchOptions = { domain: domain, term: term, pages: pages, query: query };
    setText("wgt-count-search", pages + " página(s)");
    setText("wgt-search-query-preview", query);
    updateGroupSearchLink();
    status("wgt-search-status", "Busca pronta. Abra cada página no navegador Chromium integrado do app; depois, cole o texto no Coletor para extrair os convites. Nenhum navegador externo será aberto.", "info");
    log("Pesquisa preparada no Google: " + pages + " página(s) · termo informado pelo usuário.");
    return true;
  }

  function applyFilters() {
    var records = core.filterContacts(state.contacts, currentFilters());
    renderContacts(records);
    return records;
  }

  function enqueueCurrentFilter() {
    var filtered = currentFilteredForQueue();
    var added = 0;
    var excluded = 0;
    var queued = Object.create(null);
    var i;
    for (i = 0; i < state.queue.length; i++) queued[state.queue[i]] = true;
    for (i = 0; i < filtered.length; i++) {
      if (filtered[i].consent !== true) {
        excluded++;
        continue;
      }
      if (!queued[filtered[i].id]) {
        state.queue.push(filtered[i].id);
        queued[filtered[i].id] = true;
        added++;
      }
    }
    persist();
    renderQueueSummary();
    updateCounts();
    return { added: added, excluded: excluded, total: state.queue.length };
  }

  function clearQueue() {
    var removed = state.queue.length;
    state.queue = [];
    state.cursor = 0;
    state.lastBatch = [];
    persist();
    renderQueueSummary();
    updateCounts();
    return removed;
  }

  function markConsent(id, value) {
    var item = findContactById(id);
    if (!item) return false;
    item.consent = value === "yes" ? true : (value === "no" ? false : null);
    if (item.consent !== true) {
      var next = [];
      var i;
      for (i = 0; i < state.queue.length; i++) if (state.queue[i] !== item.id) next.push(state.queue[i]);
      state.queue = next;
      state.cursor = 0;
      state.lastBatch = [];
    }
    persist();
    renderQueueSummary();
    updateCounts();
    log("Consentimento atualizado manualmente; nenhum contato foi enviado.");
    return true;
  }

  function clickAncestor(node, attribute) {
    while (node && node !== root) {
      if (node.getAttribute && node.getAttribute(attribute)) return node;
      node = node.parentNode;
    }
    return null;
  }

  function downloadText(filename, contents, mime) {
    try {
      var blob = new Blob([contents], { type: mime });
      if (window.navigator && window.navigator.msSaveOrOpenBlob) {
        window.navigator.msSaveOrOpenBlob(blob, filename);
        return true;
      }
      if (window.URL && window.URL.createObjectURL) {
        var url = window.URL.createObjectURL(blob);
        var anchor = document.createElement("a");
        anchor.href = url;
        anchor.download = filename;
        anchor.style.display = "none";
        document.body.appendChild(anchor);
        anchor.click();
        document.body.removeChild(anchor);
        window.setTimeout(function () { window.URL.revokeObjectURL(url); }, 1000);
        return true;
      }
    } catch (error) {}
    return false;
  }

  function copyText(value, textarea) {
    if (textarea) {
      textarea.focus();
      textarea.select();
    }
    try {
      return !!document.execCommand("copy");
    } catch (error) {
      return false;
    }
  }

  function doExport(format) {
    var source = inputValue("wgt-export-source") || "queue";
    var prepared = exportRecords(source);
    if (!prepared.records.length) {
      status("wgt-export-status", "Não há contatos com opt-in confirmado para exportar. Importe ou filtre uma lista e revise o consentimento.", "error");
      setText("wgt-export-count", "0 contatos prontos para exportação.");
      return false;
    }
    var contents;
    try {
      contents = core.serializeContacts(prepared.records, format);
    } catch (error) {
      status("wgt-export-status", error.message || "Não foi possível gerar o arquivo.", "error");
      return false;
    }
    var preview = byId("wgt-export-preview");
    if (preview) preview.value = contents;
    var extension = format === "json" ? "json" : format;
    var mime = format === "json" ? "application/json;charset=utf-8" : (format === "csv" ? "text/csv;charset=utf-8" : "text/plain;charset=utf-8");
    var filename = "was-a-sender-grupos-" + new Date().getTime() + "." + extension;
    var downloaded = downloadText(filename, contents, mime);
    setText("wgt-export-count", prepared.records.length + " contatos exportados; " + prepared.excluded + " pendente(s)/recusado(s) excluído(s).");
    status("wgt-export-status", downloaded ? "Arquivo local gerado: " + filename : "Prévia pronta. O navegador não iniciou o download; copie o conteúdo abaixo.", downloaded ? "success" : "warning");
    log("Exportação " + format.toUpperCase() + ": " + prepared.records.length + " contato(s) com opt-in confirmado.");
    return true;
  }

  function renderModule() {
    if (byId("was-group-tools-module")) return;
    var skin = document.documentElement.getAttribute("data-was-skin") || "grafite-v2";
    var skinLabel = skin === "cinza-v3" ? "CINZA · DESKTOP v3" : "GRAFITE · DESKTOP v2";
    root = document.createElement("section");
    root.id = "was-group-tools-module";
    root.className = "was-group-tools";
    root.setAttribute("data-skin", skin);
    root.setAttribute("aria-labelledby", "wgt-title");
    root.innerHTML =
      '<div class="wgt-heading">' +
        '<div><span class="wgt-eyebrow">MÓDULO LOCAL · SEIS FERRAMENTAS</span><h2 id="wgt-title">Links de grupos e listas</h2><p>Coleta e organização manual, com dados mantidos neste computador.</p></div>' +
        '<span class="wgt-version-badge">' + skinLabel + '</span>' +
      '</div>' +
      '<div class="wgt-tool-grid" role="tablist" aria-label="Ferramentas de links e listas">' +
        '<button type="button" class="wgt-tool-card is-active" id="wgt-card-collector" data-wgt-tab="collector" role="tab" aria-selected="true"><span class="wgt-tool-index">01</span><span class="wgt-tool-title">Coletor de Links de Grupos</span><span class="wgt-tool-desc">Extraia e organize links colados de páginas ou resultados de busca.</span><span class="wgt-tool-count" id="wgt-count-links">0 links</span></button>' +
        '<button type="button" class="wgt-tool-card" id="wgt-card-validator" data-wgt-tab="validator" role="tab" aria-selected="false"><span class="wgt-tool-index">02</span><span class="wgt-tool-title">Validador de Convites</span><span class="wgt-tool-desc">Confira domínio e formato do código; sem consulta ao WhatsApp.</span><span class="wgt-tool-count" id="wgt-count-valid">0 salvos</span></button>' +
        '<button type="button" class="wgt-tool-card" id="wgt-card-filter" data-wgt-tab="filter" role="tab" aria-selected="false"><span class="wgt-tool-index">03</span><span class="wgt-tool-title">Filtro por Nicho e DDI</span><span class="wgt-tool-desc">Importe uma lista e filtre por nicho, DDI e consentimento.</span><span class="wgt-tool-count" id="wgt-count-contacts">0 registros</span></button>' +
        '<button type="button" class="wgt-tool-card" id="wgt-card-queue" data-wgt-tab="queue" role="tab" aria-selected="false"><span class="wgt-tool-index">04</span><span class="wgt-tool-title">Gerenciador de Fila e Rotação</span><span class="wgt-tool-desc">Organize lotes locais; não envia mensagens.</span><span class="wgt-tool-count" id="wgt-count-queue">0 na fila</span></button>' +
        '<button type="button" class="wgt-tool-card" id="wgt-card-export" data-wgt-tab="export" role="tab" aria-selected="false"><span class="wgt-tool-index">05</span><span class="wgt-tool-title">Exportador para Disparo</span><span class="wgt-tool-desc">Exporte contatos com opt-in confirmado em CSV, TXT ou JSON.</span><span class="wgt-tool-count" id="wgt-count-export">0 com opt-in</span></button>' +
        '<button type="button" class="wgt-tool-card" id="wgt-card-group-search" data-wgt-tab="group-search" role="tab" aria-selected="false"><span class="wgt-tool-index">06</span><span class="wgt-tool-title">Pesquisa de Grupos por Nome</span><span class="wgt-tool-desc">Busque páginas públicas por site, nome do grupo e páginas.</span><span class="wgt-tool-count" id="wgt-count-search">0 pesquisas</span></button>' +
      '</div>' +
      '<div class="wgt-panel-wrap">' +
        '<section id="wgt-panel-collector" class="wgt-panel is-active" role="tabpanel" aria-labelledby="wgt-card-collector">' +
          '<div class="wgt-panel-heading"><div><span class="wgt-eyebrow">01 · DESCOBERTA MANUAL</span><h3>Coletor de Links de Grupos</h3></div><span class="wgt-pill">Sem scraping automático</span></div>' +
          '<p class="wgt-note">Abra a sexta ferramenta para pesquisar por site e nome do grupo no Google. Depois, cole aqui o texto da página ou convites para extrair e deduplicar apenas links no formato conhecido. A pesquisa não valida atividade nem contorna CAPTCHA ou bloqueios.</p>' +
          '<div class="wgt-form-grid"><div class="wgt-field"><label for="wgt-link-source">Fonte (opcional)</label><input id="wgt-link-source" type="text" maxlength="160" placeholder="URL da página ou observação"></div><div class="wgt-field"><label for="wgt-link-niche">Nicho (opcional)</label><input id="wgt-link-niche" type="text" maxlength="80" placeholder="ex.: esportes"></div></div>' +
          '<div class="wgt-field"><label for="wgt-collect-input">Texto da página ou links para coletar</label><textarea id="wgt-collect-input" rows="5" placeholder="Cole o texto dos resultados ou links de convite aqui…"></textarea></div>' +
          '<div class="wgt-actions"><button type="button" class="wgt-button is-primary" data-wgt-action="collect-links">Extrair e salvar links</button><span id="wgt-collector-status" class="wgt-status" role="status" aria-live="polite">Nenhum request externo será feito pelo coletor.</span></div>' +
          '<div id="wgt-link-list" class="wgt-result-block"></div>' +
        '</section>' +
        '<section id="wgt-panel-validator" class="wgt-panel" role="tabpanel" aria-labelledby="wgt-card-validator">' +
          '<div class="wgt-panel-heading"><div><span class="wgt-eyebrow">02 · VERIFICAÇÃO LOCAL</span><h3>Validador de Convites</h3></div><span class="wgt-pill">Formato ≠ convite ativo</span></div>' +
          '<p class="wgt-note">Verifica domínio e o formato do código (22 caracteres). Não abre convites, não entra em grupos e não confirma se o link foi revogado.</p>' +
          '<div class="wgt-field"><label for="wgt-validator-input">Um link por linha (também aceita texto com links)</label><textarea id="wgt-validator-input" rows="6" placeholder="https://chat.whatsapp.com/AAAAAAAAAAAAAAAAAAAAAA"></textarea></div>' +
          '<div class="wgt-actions"><button type="button" class="wgt-button is-primary" data-wgt-action="validate-input">Validar formato</button><button type="button" class="wgt-button" data-wgt-action="validate-saved">Validar links salvos</button><span id="wgt-validator-status" class="wgt-status" role="status" aria-live="polite"></span></div>' +
          '<pre id="wgt-validation-results" class="wgt-validation-results is-empty">Nenhum convite para validar.</pre>' +
        '</section>' +
        '<section id="wgt-panel-filter" class="wgt-panel" role="tabpanel" aria-labelledby="wgt-card-filter">' +
          '<div class="wgt-panel-heading"><div><span class="wgt-eyebrow">03 · LISTAS LOCAIS</span><h3>Filtro por Nicho e DDI</h3></div><span class="wgt-pill">CSV · TXT · JSON</span></div>' +
          '<p class="wgt-note">Importe uma lista de contatos Was a Sender. O DDI é comparado ao campo informado ou ao prefixo do número. Convites de grupo não contêm DDI; por isso esse filtro trabalha sobre registros de telefone.</p>' +
          '<div class="wgt-import-row"><div class="wgt-field"><label for="wgt-import-format">Formato do texto colado</label><select id="wgt-import-format"><option value="csv">CSV</option><option value="txt">TXT</option><option value="json">JSON</option></select></div><button type="button" class="wgt-button" data-wgt-action="open-contact-file">Escolher arquivo CSV/TXT/JSON</button><input id="wgt-contact-file" class="wgt-hidden-file" type="file" accept=".csv,.txt,.tsv,.json,application/json"></div>' +
          '<div class="wgt-field"><label for="wgt-contact-import">Ou cole a lista para importar</label><textarea id="wgt-contact-import" rows="5" placeholder="numero;nome;consentimento;nicho;ddi&#10;5511999999999;Ana;sim;esportes;55"></textarea></div>' +
          '<div class="wgt-actions"><button type="button" class="wgt-button is-primary" data-wgt-action="import-contact-text">Importar lista</button><span id="wgt-import-status" class="wgt-status" role="status" aria-live="polite"></span></div>' +
          '<div class="wgt-filter-grid"><div class="wgt-field"><label for="wgt-filter-niche">Nicho contém</label><input id="wgt-filter-niche" type="text" maxlength="80" placeholder="ex.: esportes"></div><div class="wgt-field"><label for="wgt-filter-ddi">DDI / prefixo</label><input id="wgt-filter-ddi" type="text" maxlength="6" placeholder="55 ou +55"></div><label class="wgt-check"><input id="wgt-only-consented" type="checkbox"><span>Mostrar somente opt-in confirmado</span></label></div>' +
          '<div class="wgt-actions"><button type="button" class="wgt-button" data-wgt-action="apply-filters">Aplicar filtros</button><button type="button" class="wgt-button" data-wgt-action="clear-filters">Limpar filtros</button><button type="button" class="wgt-button is-primary" data-wgt-action="queue-filtered">Adicionar opt-ins filtrados à fila</button></div>' +
          '<div id="wgt-filter-summary" class="wgt-mini-note">Importe uma lista para começar.</div><div id="wgt-contact-results" class="wgt-result-block"><div class="wgt-empty">Nenhum contato importado.</div></div>' +
        '</section>' +
        '<section id="wgt-panel-queue" class="wgt-panel" role="tabpanel" aria-labelledby="wgt-card-queue">' +
          '<div class="wgt-panel-heading"><div><span class="wgt-eyebrow">04 · ORGANIZAÇÃO LOCAL</span><h3>Gerenciador de Fila e Rotação</h3></div><span class="wgt-pill">Sem envio automático</span></div>' +
          '<p class="wgt-note">A rotação percorre os contatos em lotes circulares. Só entram na fila contatos com consentimento marcado como confirmado. Use o aplicativo existente para qualquer ação posterior.</p>' +
          '<div id="wgt-queue-summary" class="wgt-queue-summary">0 registro(s) na fila.</div>' +
          '<div class="wgt-form-grid"><div class="wgt-field"><label for="wgt-batch-size">Tamanho do lote</label><input id="wgt-batch-size" type="number" min="1" max="1000" value="10"></div><div class="wgt-actions wgt-queue-actions"><button type="button" class="wgt-button is-primary" data-wgt-action="next-batch">Preparar próximo lote</button><button type="button" class="wgt-button" data-wgt-action="complete-batch">Concluir lote exibido</button><button type="button" class="wgt-button" data-wgt-action="clear-queue">Limpar fila</button></div></div>' +
          '<div class="wgt-field"><label for="wgt-batch-output">Lote atual (telefones)</label><textarea id="wgt-batch-output" rows="6" readonly="readonly" placeholder="O próximo lote aparecerá aqui."></textarea></div>' +
          '<div class="wgt-actions"><button type="button" class="wgt-button" data-wgt-action="copy-batch">Copiar lote</button><span id="wgt-batch-count" class="wgt-status" role="status" aria-live="polite">Nenhum lote preparado.</span></div>' +
        '</section>' +
        '<section id="wgt-panel-export" class="wgt-panel" role="tabpanel" aria-labelledby="wgt-card-export">' +
          '<div class="wgt-panel-heading"><div><span class="wgt-eyebrow">05 · SAÍDA COMPATÍVEL</span><h3>Exportador para Disparo</h3></div><span class="wgt-pill">CSV · TXT · JSON</span></div>' +
          '<p class="wgt-note">Os formatos seguem o esquema de contatos Was a Sender (numero, nome e consentimento). Por segurança, só são exportados números com opt-in confirmado; CSV/JSON preservam também nicho e DDI.</p>' +
          '<div class="wgt-form-grid"><div class="wgt-field"><label for="wgt-export-source">Origem</label><select id="wgt-export-source"><option value="queue">Fila atual</option><option value="filtered">Resultado dos filtros</option></select></div><div class="wgt-actions wgt-export-actions"><button type="button" class="wgt-button is-primary" data-wgt-action="export-csv">Exportar CSV</button><button type="button" class="wgt-button" data-wgt-action="export-txt">Exportar TXT</button><button type="button" class="wgt-button" data-wgt-action="export-json">Exportar JSON</button></div></div>' +
          '<div id="wgt-export-count" class="wgt-mini-note">0 contatos prontos para exportação.</div><div class="wgt-field"><label for="wgt-export-preview">Prévia do arquivo gerado</label><textarea id="wgt-export-preview" rows="8" readonly="readonly" placeholder="A prévia do CSV, TXT ou JSON aparecerá aqui."></textarea></div>' +
          '<div class="wgt-actions"><button type="button" class="wgt-button" data-wgt-action="copy-export">Copiar prévia</button><span id="wgt-export-status" class="wgt-status" role="status" aria-live="polite"></span></div>' +
        '</section>' +
        '<section id="wgt-panel-group-search" class="wgt-panel" role="tabpanel" aria-labelledby="wgt-card-group-search">' +
          '<div class="wgt-panel-heading"><div><span class="wgt-eyebrow">06 · PESQUISA PÚBLICA</span><h3>Pesquisa de Grupos por Nome</h3></div><span class="wgt-pill">Google · 10 resultados por página</span></div>' +
          '<p class="wgt-note">A consulta segue o formato da extensão: site selecionado + nome digitado como termo + link de convite do WhatsApp. O Google pode retornar páginas que mencionam as palavras, não uma correspondência oficial do nome do grupo. Só páginas públicas indexadas são pesquisadas; o convite não é verificado. Abra cada página manualmente no navegador Chromium integrado do app e cole o texto no Coletor. Esta busca nunca abre o Internet Explorer nem um navegador externo. Campo vazio não usa palavra-chave padrão.</p>' +
          '<div class="wgt-form-grid"><div class="wgt-field"><label for="wgt-search-domain">Target Website / site alvo</label><select id="wgt-search-domain"><option value="www.facebook.com">www.facebook.com</option><option value="www.twitter.com">www.twitter.com</option><option value="www.linkedin.com">www.linkedin.com</option><option value="www.instagram.com">www.instagram.com</option><option value="www.pinterest.com">www.pinterest.com</option><option value="www.youtube.com">www.youtube.com</option></select></div><div class="wgt-field"><label for="wgt-search-custom-domain">Outro domínio (opcional; substitui o site acima)</label><input id="wgt-search-custom-domain" type="text" maxlength="253" placeholder="ex.: grupos.exemplo.com"></div></div>' +
          '<div class="wgt-form-grid"><div class="wgt-field"><label for="wgt-search-keyword">Nome do grupo (termo da consulta)</label><input id="wgt-search-keyword" type="text" maxlength="120" placeholder="ex.: Clube de fotografia"></div><div class="wgt-field"><label for="wgt-search-pages">Search Pages / páginas (1–99)</label><input id="wgt-search-pages" type="number" min="1" max="99" value="1"></div></div>' +
          '<div class="wgt-form-grid"><div class="wgt-field"><label for="wgt-search-page-number">Página de resultados para abrir</label><select id="wgt-search-page-number" disabled="disabled"><option value="1">Página 1</option></select></div><div class="wgt-actions"><button type="button" class="wgt-button is-primary" data-wgt-action="make-search">Montar pesquisa</button><a id="wgt-search-link" class="wgt-link-button is-hidden" href="#" target="_self" aria-label="Abrir a pesquisa no navegador Chromium integrado do app">Abrir no navegador do app</a></div></div>' +
          '<div id="wgt-search-query-preview" class="wgt-query-preview" aria-live="polite"></div><div id="wgt-search-status" class="wgt-status" role="status" aria-live="polite">Informe um nome para montar a consulta.</div>' +
        '</section>' +
      '</div>' +
      '<div id="wgt-storage-notice" class="wgt-storage-notice" role="status"></div>' +
      '<div class="wgt-log-panel"><div class="wgt-log-heading"><strong>Log local</strong><span>Somente contagens e ações; nenhum número ou link é gravado no log.</span></div><pre id="wgt-activity-log" class="wgt-log-list is-empty">Ainda não há operações registradas.</pre></div>';

    var host = document.querySelector(".mainsection") || document.body;
    host.appendChild(root);
    root.addEventListener("click", onClick, false);
    root.addEventListener("change", onChange, false);
    renderAll();
    setOpenTool(activeTool);
    installSearchHook();
  }

  function onClick(event) {
    var target = event.target || event.srcElement;
    var tab = clickAncestor(target, "data-wgt-tab");
    if (tab) {
      setOpenTool(tab.getAttribute("data-wgt-tab"));
      var i;
      for (i = 0; i < TOOL_DEFS.length; i++) {
        var item = byId("wgt-card-" + TOOL_DEFS[i].id);
        if (item) item.setAttribute("aria-selected", TOOL_DEFS[i].id === activeTool ? "true" : "false");
      }
      return;
    }
    var button = clickAncestor(target, "data-wgt-action");
    if (!button) return;
    var action = button.getAttribute("data-wgt-action");
    if (action === "make-search") {
      buildSearch();
    } else if (action === "collect-links") {
      var result = addInviteRecords(inputValue("wgt-collect-input"), inputValue("wgt-link-source"), inputValue("wgt-link-niche"));
      if (!result.found) {
        status("wgt-collector-status", "Nenhum convite no formato chat.whatsapp.com com código de 22 caracteres foi encontrado.", "warning");
        log("Coleta concluída sem links reconhecidos.");
      } else {
        status("wgt-collector-status", result.added + " link(s) novo(s); " + result.duplicates + " duplicado(s); " + result.found + " encontrado(s). Validade/atividade não confirmada.", "success");
        log("Coletados " + result.added + " link(s); " + result.duplicates + " duplicado(s) ignorado(s).");
      }
    } else if (action === "validate-input") {
      var validation = core.validateInviteLines(inputValue("wgt-validator-input"));
      renderValidator(validation);
      status("wgt-validator-status", validation.valid + " no formato; " + validation.duplicates + " duplicado(s); " + validation.invalid + " inválido(s). Nenhuma consulta externa foi feita.", validation.invalid ? "warning" : "success");
      log("Validação local: " + validation.valid + " formato(s) válido(s), " + validation.invalid + " inválido(s).");
    } else if (action === "validate-saved") {
      var savedResult = api.validateSavedLinks();
      renderValidator(savedResult);
      status("wgt-validator-status", savedResult.valid + " no formato; " + savedResult.duplicates + " duplicado(s); " + savedResult.invalid + " inválido(s). Atividade do convite continua não confirmada.", savedResult.invalid ? "warning" : "success");
      log("Revalidados localmente " + savedResult.total + " link(s) salvo(s).");
    } else if (action === "open-contact-file") {
      var fileInput = byId("wgt-contact-file");
      if (fileInput) fileInput.click();
    } else if (action === "import-contact-text") {
      importContactText(inputValue("wgt-contact-import"), inputValue("wgt-import-format"));
    } else if (action === "apply-filters") {
      var filtered = applyFilters();
      status("wgt-import-status", "Filtro aplicado a " + filtered.length + " de " + state.contacts.length + " contato(s).", "info");
      log("Filtros aplicados; " + filtered.length + " registro(s) correspondem.");
    } else if (action === "clear-filters") {
      var niche = byId("wgt-filter-niche");
      var ddi = byId("wgt-filter-ddi");
      var only = byId("wgt-only-consented");
      if (niche) niche.value = "";
      if (ddi) ddi.value = "";
      if (only) only.checked = false;
      renderContacts(state.contacts);
      status("wgt-import-status", "Filtros limpos.", "info");
    } else if (action === "queue-filtered") {
      var queued = enqueueCurrentFilter();
      status("wgt-import-status", queued.added + " contato(s) com opt-in confirmado adicionados; " + queued.excluded + " sem confirmação excluído(s).", "success");
      log("Fila atualizada: " + queued.added + " opt-in(s) adicionado(s); pendentes/recusados não entraram.");
    } else if (action === "next-batch") {
      var amount = parseInt(inputValue("wgt-batch-size"), 10);
      if (isNaN(amount) || amount < 1 || amount > 1000) {
        status("wgt-batch-count", "Informe um lote entre 1 e 1000.", "error");
      } else {
        var next = api.nextBatch(amount);
        renderBatch(next.batch);
        if (!next.batch.length) status("wgt-batch-count", "A fila está vazia. Importe e filtre contatos com opt-in.", "warning");
        else status("wgt-batch-count", next.batch.length + " contato(s) no lote; rotação local atualizada.", "success");
        log(next.batch.length ? "Próximo lote preparado: " + next.batch.length + " contato(s)." : "Tentativa de preparar lote com fila vazia.");
      }
    } else if (action === "complete-batch") {
      var completed = api.completeLastBatch();
      renderBatch([]);
      renderQueueSummary();
      updateCounts();
      status("wgt-batch-count", completed + " contato(s) removido(s) da fila.", completed ? "success" : "warning");
      log("Lote concluído localmente; " + completed + " item(ns) retirado(s) da fila.");
    } else if (action === "clear-queue") {
      var removed = clearQueue();
      renderBatch([]);
      status("wgt-batch-count", removed ? "Fila limpa." : "A fila já estava vazia.", removed ? "success" : "info");
      log("Fila local limpa: " + removed + " registro(s) removido(s).");
    } else if (action === "copy-batch") {
      var batch = byId("wgt-batch-output");
      status("wgt-batch-count", copyText(batch ? batch.value : "", batch) ? "Lote copiado." : "Não foi possível copiar; selecione e copie o conteúdo manualmente.", "info");
    } else if (action === "export-csv") {
      doExport("csv");
    } else if (action === "export-txt") {
      doExport("txt");
    } else if (action === "export-json") {
      doExport("json");
    } else if (action === "copy-export") {
      var output = byId("wgt-export-preview");
      status("wgt-export-status", copyText(output ? output.value : "", output) ? "Prévia copiada." : "Não foi possível copiar; selecione e copie a prévia manualmente.", "info");
    }
  }

  function onChange(event) {
    var target = event.target || event.srcElement;
    if (!target) return;
    if (target.id === "wgt-search-page-number") {
      updateGroupSearchLink();
      return;
    }
    if (target.id === "wgt-contact-file") {
      readContactFile(target);
      return;
    }
    var consentId = target.getAttribute && target.getAttribute("data-wgt-consent-id");
    if (consentId) {
      markConsent(consentId, target.value);
      renderContacts(core.filterContacts(state.contacts, currentFilters()));
      status("wgt-import-status", "Consentimento atualizado para " + consentLabel(findContactById(consentId) ? findContactById(consentId).consent : null) + ".", "info");
    }
  }

  function importContactText(source, format) {
    try {
      var parsed = core.parseContacts(source, format);
      if (!parsed.contacts.length) {
        status("wgt-import-status", "Nenhum telefone válido foi encontrado; confira as colunas numero/phone e o formato.", "warning");
        renderContacts([]);
        log("Importação sem números válidos; " + parsed.skipped + " linha(s) ignorada(s).");
        return false;
      }
      var result = addContacts(parsed);
      status("wgt-import-status", result.added + " contato(s) adicionado(s); " + result.duplicates + " duplicado(s) ignorado(s); " + result.skipped + " linha(s) inválida(s)/limite.", "success");
      log("Lista importada localmente: " + result.added + " novo(s), " + result.duplicates + " duplicado(s), " + result.skipped + " ignorado(s).");
      return true;
    } catch (error) {
      status("wgt-import-status", error.message || "Não foi possível importar esta lista.", "error");
      log("Falha ao importar lista: " + (error.message || "formato inválido"));
      return false;
    }
  }

  function readContactFile(input) {
    var file = input && input.files && input.files.length ? input.files[0] : null;
    if (!file) return;
    if (file.size > MAX_FILE_BYTES) {
      status("wgt-import-status", "O arquivo excede o limite local de 5 MB.", "error");
      input.value = "";
      return;
    }
    var filename = text(file.name).toLowerCase();
    var format = filename.split(".").pop();
    if (["csv", "txt", "tsv", "json"].indexOf(format) === -1) {
      status("wgt-import-status", "Formato não suportado. Escolha CSV, TXT ou JSON.", "error");
      input.value = "";
      return;
    }
    try {
      var reader = new FileReader();
      reader.onload = function (event) {
        importContactText(event.target.result, format);
        input.value = "";
      };
      reader.onerror = function () {
        status("wgt-import-status", "Não foi possível ler o arquivo selecionado.", "error");
        input.value = "";
      };
      reader.readAsText(file, "UTF-8");
    } catch (error) {
      status("wgt-import-status", error.message || "Leitura de arquivo indisponível neste WebBrowser.", "error");
      input.value = "";
    }
  }

  function installSearchHook() {
    var original = window.wasFilterTools;
    if (typeof original !== "function" || original._wasGroupToolsHook) return;
    var wrapped = function (query) {
      original(query);
      var filter = core.fold(query || "");
      var visible = 0;
      var firstVisible = "";
      var activeVisible = false;
      var i;
      for (i = 0; i < TOOL_DEFS.length; i++) {
        var card = byId("wgt-card-" + TOOL_DEFS[i].id);
        if (!card) continue;
        var searchable = core.fold(TOOL_DEFS[i].title + " " + TOOL_DEFS[i].description);
        var matches = !filter || searchable.indexOf(filter) !== -1;
        if (matches) {
          removeClass(card, "is-search-hidden");
          visible++;
          if (!firstVisible) firstVisible = TOOL_DEFS[i].id;
          if (TOOL_DEFS[i].id === activeTool) activeVisible = true;
        } else {
          addClass(card, "is-search-hidden");
        }
      }
      if (root) {
        if (visible) removeClass(root, "is-search-hidden");
        else addClass(root, "is-search-hidden");
      }
      if (!activeVisible && firstVisible) setOpenTool(firstVisible);
    };
    wrapped._wasGroupToolsHook = true;
    window.wasFilterTools = wrapped;
  }

  var api = {
    version: 1,
    getSnapshot: function () {
      return JSON.parse(JSON.stringify(state));
    },
    collectFromText: function (source, sourceName, niche) {
      var result = addInviteRecords(source, sourceName, niche);
      updateCounts();
      renderLinks();
      return result;
    },
    validateText: function (source) {
      return core.validateInviteLines(source);
    },
    validateSavedLinks: function () {
      var raw = [];
      var i;
      for (i = 0; i < state.links.length; i++) raw.push(state.links[i].url);
      var result = core.validateInviteLines(raw.join("\n"));
      for (i = 0; i < state.links.length; i++) {
        state.links[i].status = i < result.rows.length ? result.rows[i].status + " · atividade não confirmada" : "inválido";
      }
      persist();
      updateCounts();
      renderLinks();
      return result;
    },
    importContactsText: function (source, format) {
      var parsed = core.parseContacts(source, format);
      return addContacts(parsed);
    },
    filterContacts: function (filters) {
      return core.filterContacts(state.contacts, filters || {});
    },
    enqueueFiltered: function (filters) {
      var options = filters || {};
      options.onlyConsented = false;
      var list = core.filterContacts(state.contacts, options);
      var seen = Object.create(null);
      var i;
      for (i = 0; i < state.queue.length; i++) seen[state.queue[i]] = true;
      var added = 0;
      var excluded = 0;
      for (i = 0; i < list.length; i++) {
        if (list[i].consent !== true) {
          excluded++;
          continue;
        }
        if (!seen[list[i].id]) {
          state.queue.push(list[i].id);
          seen[list[i].id] = true;
          added++;
        }
      }
      persist();
      updateCounts();
      renderQueueSummary();
      return { added: added, excluded: excluded, total: state.queue.length };
    },
    nextBatch: function (batchSize) {
      var items = recordsFromQueue();
      var result = core.rotateQueue(items, batchSize, state.cursor);
      state.cursor = result.cursor;
      state.lastBatch = [];
      var i;
      for (i = 0; i < result.batch.length; i++) state.lastBatch.push(result.batch[i].id);
      persist();
      return result;
    },
    completeLastBatch: function () {
      var completedIds = Object.create(null);
      var i;
      for (i = 0; i < state.lastBatch.length; i++) completedIds[state.lastBatch[i]] = true;
      var next = [];
      for (i = 0; i < state.queue.length; i++) if (!completedIds[state.queue[i]]) next.push(state.queue[i]);
      var removed = state.queue.length - next.length;
      state.queue = next;
      state.cursor = 0;
      state.lastBatch = [];
      persist();
      updateCounts();
      renderQueueSummary();
      return removed;
    },
    clearQueue: clearQueue,
    exportData: function (format, source) {
      var prepared = exportRecords(source || "queue");
      return {
        text: core.serializeContacts(prepared.records, format),
        count: prepared.records.length,
        excluded: prepared.excluded,
        sourceCount: prepared.sourceCount
      };
    },
    setConsent: markConsent,
    openTool: setOpenTool,
    resetForTest: function () {
      state = emptyState();
      lastFiltered = [];
      try { if (window.localStorage) window.localStorage.removeItem(STORAGE_KEY); } catch (error) {}
      renderAll();
      return true;
    }
  };
  window.WasGroupTools = api;

  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", renderModule, false);
  else renderModule();
})(window, document, window.WasGroupToolsCore);
