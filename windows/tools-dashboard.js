/* WAS A SENDER — Reorganização visual e busca do catálogo (20 ferramentas reais)
 * Preserva 100% dos nós Box_*, div.card, data-id e funções chamadas pelo C#:
 * changeLabel(id, text), changeLabelByClass(cls, text), setEnableDesable(id, val), setPrimaryColor(r, g, b).
 * Compatível com IE11 (ES5 puro).
 */
(function () {
  var SECTIONS = [
    {
      key: "extratores",
      chipLabel: "Extratores (5)",
      titleId: "txt_DataExtractor",
      defaultTitle: "Extratores de Dados",
      tag: "Extrator",
      boxes: [
        "Box_GetGroupMembers",
        "Box_ContactListGrabber",
        "Box_GrabActiveGroupMembers",
        "Box_GrabChatList",
        "Box_PollReport"
      ]
    },
    {
      key: "grupos",
      chipLabel: "Grupos (5)",
      titleId: "txt_Grouptools",
      defaultTitle: "Ferramentas de Grupo",
      tag: "Grupos",
      boxes: [
        "Box_GetWhatsAppGroupLinksfromweb",
        "Box_AutoGroupJoiner",
        "Box_BulkAddGroupMembers",
        "Box_GroupFinder",
        "Box_BulkGroupGenerator"
      ]
    },
    {
      key: "automacoes",
      chipLabel: "Automações (5)",
      titleId: "txt_Automations_n_Filtrations",
      defaultTitle: "Automações e Filtros",
      tag: "Automação",
      boxes: [
        "Box_WhatsAppAutoreplyBot",
        "Box_WhatsAppNumberFilter",
        "Box_WhatsAppWarmer",
        "Box_WhatsAppWarmerGroup",
        "Box_GoogleContactCSVGenerator"
      ]
    },
    {
      key: "leads",
      chipLabel: "Geração de Leads (5)",
      titleId: "txt_LeadGenerationtools",
      defaultTitle: "Geração de Leads",
      tag: "Leads",
      boxes: [
        "Box_GoogleMagDataExtractor",
        "Box_WebsiteEmailMobileExtractor",
        "Box_SocialMediaExtractor",
        "Box_GroupLinkVerify",
        "Box_Scheduler"
      ]
    }
  ];

  var META = {
    Box_GetGroupMembers: {
      title: "Extrair Membros de Grupos",
      desc: "Capture participantes de qualquer grupo ou comunidade do WhatsApp em planilha.",
      cta: "Extrair agora"
    },
    Box_ContactListGrabber: {
      title: "Extrair Lista de Contatos",
      desc: "Exporte todos os contatos salvos e a lista de grupos vinculados à sua conta.",
      cta: "Extrair agora"
    },
    Box_GrabActiveGroupMembers: {
      title: "Extrair Membros Ativos",
      desc: "Colete apenas os participantes que interagiram recentemente em um grupo.",
      cta: "Extrair agora"
    },
    Box_GrabChatList: {
      title: "Extrair Lista de Conversas",
      desc: "Exporte todas as conversas do chat ou filtre contatos por etiqueta.",
      cta: "Extrair agora"
    },
    Box_PollReport: {
      title: "Relatório de Enquetes",
      desc: "Consulte opções votadas, números respondentes e exporte o resultado.",
      cta: "Abrir relatório"
    },
    Box_GetWhatsAppGroupLinksfromweb: {
      title: "Links de Grupos na Web",
      desc: "Abra qualquer página no navegador e colete automaticamente links de convite.",
      cta: "Extrair agora"
    },
    Box_AutoGroupJoiner: {
      title: "Entrar em Grupos Auto",
      desc: "Importe uma lista de links e ingresse em grupos com intervalo anti-ban.",
      cta: "Iniciar agora"
    },
    Box_BulkAddGroupMembers: {
      title: "Adicionar Membros em Massa",
      desc: "Adicione contatos em lote a um grupo escolhido com atraso configurável.",
      cta: "Iniciar agora"
    },
    Box_GroupFinder: {
      title: "Localizador de Grupos",
      desc: "Encontre links públicos de grupos por palavra-chave e importe no fluxo.",
      cta: "Iniciar busca"
    },
    Box_BulkGroupGenerator: {
      title: "Gerador de Grupos em Massa",
      desc: "Crie vários grupos automaticamente com prefixo, sufixo e numeração.",
      cta: "Iniciar agora"
    },
    Box_WhatsAppAutoreplyBot: {
      title: "Bot de Resposta Automática",
      desc: "Configure regras de palavra-chave, anexos, enquetes e resposta padrão.",
      cta: "Configurar bot"
    },
    Box_WhatsAppNumberFilter: {
      title: "Filtro de Números",
      desc: "Valide quais números possuem WhatsApp ativo e identifique contas comerciais.",
      cta: "Iniciar filtro"
    },
    Box_WhatsAppWarmer: {
      title: "Aquecedor de Contas",
      desc: "Troque conversas automáticas entre contas para aumentar a reputação do chip.",
      cta: "Iniciar agora"
    },
    Box_WhatsAppWarmerGroup: {
      title: "Aquecedor de Grupos",
      desc: "Simule interações naturais entre múltiplas contas em grupos comuns.",
      cta: "Iniciar agora"
    },
    Box_GoogleContactCSVGenerator: {
      title: "Gerador de CSV Google",
      desc: "Converta listas de números em CSV pronto para importar no Google Contatos.",
      cta: "Iniciar agora"
    },
    Box_GoogleMagDataExtractor: {
      title: "Extrator do Google Maps",
      desc: "Capture empresas, telefones, endereços, sites, avaliações e e-mails.",
      cta: "Extrair agora"
    },
    Box_WebsiteEmailMobileExtractor: {
      title: "Extrator de E-mail e Telefone",
      desc: "Varra URLs e sublinks de sites para coletar e-mails e telefones públicos.",
      cta: "Extrair agora"
    },
    Box_SocialMediaExtractor: {
      title: "Extrator de Redes Sociais",
      desc: "Busque contatos por palavra-chave, localização e domínio em redes sociais.",
      cta: "Extrair agora"
    },
    Box_GroupLinkVerify: {
      title: "Verificador de Links",
      desc: "Valide em massa links de convite, nome, participantes e status do grupo.",
      cta: "Verificar agora"
    },
    Box_Scheduler: {
      title: "Agendamentos de Envio",
      desc: "Acompanhe, edite, duplique ou execute campanhas programadas com data e hora.",
      cta: "Abrir agenda"
    }
  };

  var activeCategory = "all";
  var activeQuery = "";
  var sectionEls = [];
  var disabledMap = {};
  var emptyEl = null;
  var countEl = null;

  function normalizeText(s) {
    if (!s) return "";
    return String(s)
      .toLowerCase()
      .replace(/[áàâãä]/g, "a")
      .replace(/[éèêë]/g, "e")
      .replace(/[íìîï]/g, "i")
      .replace(/[óòôõö]/g, "o")
      .replace(/[úùûü]/g, "u")
      .replace(/ç/g, "c")
      .replace(/\s+/g, " ")
      .replace(/^\s+|\s+$/g, "");
  }

  function cleanLabel(s) {
    if (!s) return s;
    return String(s)
      .replace(/\bdo plataforma\b/gi, "do WhatsApp")
      .replace(/\bno plataforma\b/gi, "no WhatsApp")
      .replace(/\bda plataforma\b/gi, "do WhatsApp")
      .replace(/\bde plataforma\b/gi, "do WhatsApp")
      .replace(/\bplataforma\b/gi, "WhatsApp");
  }

  function stampDataId(el, dataId) {
    if (!el || !dataId) return;
    if (el.setAttribute) {
      el.setAttribute("data-id", dataId);
    }
    var children = el.children || el.childNodes;
    if (!children) return;
    for (var i = 0; i < children.length; i++) {
      var ch = children[i];
      if (ch && ch.nodeType === 1 && ch.tagName !== "BUTTON") {
        stampDataId(ch, dataId);
      }
    }
  }

  function applyFilter() {
    var q = normalizeText(activeQuery);
    var totalVisible = 0;
    for (var s = 0; s < sectionEls.length; s++) {
      var item = sectionEls[s];
      var catMatch = (activeCategory === "all" || activeCategory === item.def.key);
      var rowVisible = 0;
      for (var b = 0; b < item.boxes.length; b++) {
        var entry = item.boxes[b];
        var isDisabled = !!disabledMap[entry.id];
        var textMatch = !q || entry.searchText.indexOf(q) !== -1;
        var show = catMatch && textMatch && !isDisabled;
        if (show) {
          entry.el.className = entry.el.className.replace(/\bwas-is-filtered-out\b/g, "");
          if (entry.el.style.display === "none" && !isDisabled) {
            entry.el.style.display = "";
          }
          rowVisible++;
          totalVisible++;
        } else {
          if (entry.el.className.indexOf("was-is-filtered-out") === -1) {
            entry.el.className = (entry.el.className ? entry.el.className + " " : "") + "was-is-filtered-out";
          }
        }
      }
      if (rowVisible > 0) {
        item.wrap.style.display = "";
        if (item.badge) item.badge.innerHTML = rowVisible + (rowVisible === 1 ? " ferramenta" : " ferramentas");
      } else {
        item.wrap.style.display = "none";
      }
    }
    if (countEl) {
      countEl.innerHTML = totalVisible + (totalVisible === 1 ? " ativa" : " ativas");
    }
    if (emptyEl) {
      if (totalVisible === 0) {
        emptyEl.innerHTML = "Nenhuma ferramenta encontrada para <strong>" +
          String(activeQuery).replace(/</g, "&lt;").replace(/>/g, "&gt;") + "</strong>.";
        emptyEl.className = "was-empty-state is-visible";
      } else {
        emptyEl.className = "was-empty-state";
      }
    }
  }

  function refreshSearchIndex() {
    for (var s = 0; s < sectionEls.length; s++) {
      var item = sectionEls[s];
      for (var b = 0; b < item.boxes.length; b++) {
        var entry = item.boxes[b];
        var t = entry.titleEl ? (entry.titleEl.innerText || entry.titleEl.textContent || "") : "";
        var d = entry.descEl ? (entry.descEl.innerText || entry.descEl.textContent || "") : "";
        entry.searchText = normalizeText(t + " " + d + " " + item.def.defaultTitle + " " + entry.id + " " + (entry.dataId || ""));
      }
    }
  }

  function build() {
    var root = document.querySelector(".mainsection");
    if (!root) root = document.body;

    // Preserva zoom legado oculto e remove espaçamentos inline antigos
    document.body.style.backgroundColor = "#131316";
    document.body.style.color = "#f4f4f5";

    // Coleta todas as 20 caixas e cabeçalhos originais antes de ocultar o DOM legado
    var collectedSections = [];
    var iconIndex = 0;
    for (var s = 0; s < SECTIONS.length; s++) {
      var def = SECTIONS[s];
      var secWrap = document.createElement("div");
      secWrap.className = "was-sec";
      secWrap.setAttribute("data-section", def.key);

      var head = document.createElement("div");
      head.className = "was-sec-head";

      var dot = document.createElement("span");
      dot.className = "was-sec-dot";
      head.appendChild(dot);

      var titleNode = document.getElementById(def.titleId);
      if (titleNode) {
        titleNode.innerHTML = def.defaultTitle;
        head.appendChild(titleNode);
      } else {
        var fallbackTitle = document.createElement("h4");
        fallbackTitle.id = def.titleId;
        fallbackTitle.className = "was-sec-title";
        fallbackTitle.innerHTML = def.defaultTitle;
        head.appendChild(fallbackTitle);
      }

      var line = document.createElement("span");
      line.className = "was-sec-line";
      head.appendChild(line);

      var badge = document.createElement("span");
      badge.className = "was-sec-badge";
      badge.innerHTML = def.boxes.length + " ferramentas";
      head.appendChild(badge);
      secWrap.appendChild(head);

      var row = document.createElement("div");
      row.className = "was-grid-row";

      var boxEntries = [];
      for (var b = 0; b < def.boxes.length; b++) {
        iconIndex++;
        var boxId = def.boxes[b];
        var box = document.getElementById(boxId);
        if (!box) continue;

        var card = box.querySelector(".card");
        if (!card) continue;
        // Garante class="card" exato (exigido pelo test-tools-dashboard)
        card.className = "card";
        if (card.parentNode !== box) {
          box.appendChild(card);
        }

        var btn = card.querySelector("button[data-id]") || card.querySelector("button");
        var dataId = btn ? (btn.getAttribute("data-id") || "") : "";
        var titleEl = card.querySelector("h5[id^='txt']") || card.querySelector("h5");
        var meta = META[boxId] || { title: "", desc: "", cta: "Iniciar agora" };

        // Remove classes de grade Bootstrap que forçam largura/padding indesejado
        box.className = "was-box";
        box.removeAttribute("style");

        // Oculta filhos antigos do card exceto título e botão (que vamos reposicionar)
        var oldChildren = [];
        for (var c = 0; c < card.children.length; c++) {
          oldChildren.push(card.children[c]);
        }
        // Remove imagens antigas para garantir exatamente 1 <img> no box
        var oldImgs = box.getElementsByTagName("img");
        for (var ii = oldImgs.length - 1; ii >= 0; ii--) {
          if (oldImgs[ii].parentNode) oldImgs[ii].parentNode.removeChild(oldImgs[ii]);
        }

        // Cria header do card com ícone + tag
        var top = document.createElement("div");
        top.className = "was-card-top";
        var iconWrap = document.createElement("div");
        iconWrap.className = "was-icon-wrap";
        var img = document.createElement("img");
        img.src = "images/was-tools/t" + iconIndex + ".png";
        img.alt = meta.title || boxId;
        iconWrap.appendChild(img);
        top.appendChild(iconWrap);

        var tag = document.createElement("span");
        tag.className = "was-cat-tag";
        tag.innerHTML = def.tag;
        top.appendChild(tag);

        var descEl = document.createElement("p");
        descEl.className = "was-card-desc";
        descEl.innerHTML = meta.desc;

        // Oculta restos antigos (steps 1) 2) 3), wrappers MDB vazios)
        for (var k = 0; k < oldChildren.length; k++) {
          var oc = oldChildren[k];
          if (oc === titleEl || oc === btn) continue;
          if (titleEl && oc.contains(titleEl)) {
            card.appendChild(titleEl);
          }
          if (btn && oc.contains(btn)) {
            card.appendChild(btn);
          }
          if (oc.parentNode) {
            oc.className = (oc.className ? oc.className + " " : "") + "was-legacy-hidden";
            oc.style.display = "none";
          }
        }

        if (titleEl) {
          titleEl.className = "card-title";
          titleEl.removeAttribute("style");
          if (meta.title) titleEl.innerHTML = meta.title;
        }

        if (btn) {
          btn.className = "btn";
          btn.removeAttribute("style");
          btn.innerHTML = meta.cta || "Iniciar agora";
          if (dataId) btn.setAttribute("data-id", dataId);
        }

        // Monta estrutura limpa dentro de div.card
        card.insertBefore(top, card.firstChild);
        if (titleEl) top.parentNode.insertBefore(titleEl, top.nextSibling);
        if (titleEl) titleEl.parentNode.insertBefore(descEl, titleEl.nextSibling);
        else top.parentNode.insertBefore(descEl, top.nextSibling);
        if (btn) card.appendChild(btn);

        // Estampa data-id em todo o card clicável (exceto criando 2o <button>)
        if (dataId) {
          stampDataId(card, dataId);
        }

        row.appendChild(box);
        boxEntries.push({
          id: boxId,
          dataId: dataId,
          el: box,
          titleEl: titleEl,
          descEl: descEl,
          btn: btn,
          searchText: ""
        });
      }

      secWrap.appendChild(row);
      collectedSections.push({ def: def, wrap: secWrap, badge: badge, boxes: boxEntries });
    }

    // Oculta containers legados vazios do HTML original dentro do root
    for (var r = 0; r < root.children.length; r++) {
      root.children[r].className = (root.children[r].className ? root.children[r].className + " " : "") + "was-hidden-legacy";
      root.children[r].style.display = "none";
    }

    // Barra superior de filtro por categoria (sem controles de zoom duplicados)
    var bar = document.createElement("div");
    bar.className = "was-catalog-bar";

    var tWrap = document.createElement("div");
    tWrap.className = "was-catalog-title-wrap";
    var hTitle = document.createElement("span");
    hTitle.className = "was-catalog-title";
    hTitle.innerHTML = "Catálogo de Ferramentas";
    countEl = document.createElement("span");
    countEl.className = "was-catalog-count";
    countEl.innerHTML = "20 ativas";
    tWrap.appendChild(hTitle);
    tWrap.appendChild(countEl);

    // Controle discreto de escala (padrão 95%, ajustável de 70% a 140%)
    var scalePct = 95;
    try {
      var savedScale = window.localStorage ? parseInt(window.localStorage.getItem("was_tools_scale_pct"), 10) : NaN;
      if (!isNaN(savedScale) && savedScale >= 70 && savedScale <= 140) scalePct = savedScale;
    } catch (e) {}
    var scalePill = document.createElement("span");
    scalePill.className = "was-scale-pill";
    scalePill.title = "Tamanho dos itens (padrão 95%)";
    var scaleDec = document.createElement("span");
    scaleDec.className = "was-scale-btn";
    scaleDec.innerHTML = "&minus;";
    scaleDec.title = "Diminuir tamanho";
    var scaleVal = document.createElement("span");
    scaleVal.className = "was-scale-val";
    scaleVal.title = "Clique para restaurar 95%";
    var scaleInc = document.createElement("span");
    scaleInc.className = "was-scale-btn";
    scaleInc.innerHTML = "+";
    scaleInc.title = "Aumentar tamanho";
    function applyScale(next, persist) {
      if (next < 70) next = 70;
      if (next > 140) next = 140;
      scalePct = next;
      try {
        document.documentElement.style.zoom = (scalePct / 100).toFixed(2);
      } catch (e) {}
      scaleVal.innerHTML = scalePct + "%";
      if (persist) {
        try {
          if (window.localStorage) window.localStorage.setItem("was_tools_scale_pct", String(scalePct));
        } catch (e) {}
      }
    }
    scaleDec.onclick = function () { applyScale(scalePct - 5, true); };
    scaleInc.onclick = function () { applyScale(scalePct + 5, true); };
    scaleVal.onclick = function () { applyScale(95, true); };
    scalePill.appendChild(scaleDec);
    scalePill.appendChild(scaleVal);
    scalePill.appendChild(scaleInc);
    tWrap.appendChild(scalePill);
    applyScale(scalePct, false);

    bar.appendChild(tWrap);

    var chipsWrap = document.createElement("div");
    chipsWrap.className = "was-filter-chips";
    var chipDefs = [{ key: "all", label: "Todas (20)" }];
    for (var cs = 0; cs < SECTIONS.length; cs++) {
      chipDefs.push({ key: SECTIONS[cs].key, label: SECTIONS[cs].chipLabel });
    }
    var chipNodes = [];
    for (var ci = 0; ci < chipDefs.length; ci++) {
      (function (cd) {
        var chip = document.createElement("span");
        chip.className = "was-chip" + (cd.key === "all" ? " is-active" : "");
        chip.innerHTML = cd.label;
        chip.onclick = function () {
          activeCategory = cd.key;
          for (var j = 0; j < chipNodes.length; j++) {
            chipNodes[j].node.className = "was-chip" + (chipNodes[j].key === activeCategory ? " is-active" : "");
          }
          applyFilter();
        };
        chipsWrap.appendChild(chip);
        chipNodes.push({ key: cd.key, node: chip });
      })(chipDefs[ci]);
    }
    bar.appendChild(chipsWrap);
    root.insertBefore(bar, root.firstChild);

    for (var ns = 0; ns < collectedSections.length; ns++) {
      root.appendChild(collectedSections[ns].wrap);
    }

    emptyEl = document.createElement("div");
    emptyEl.className = "was-empty-state";
    root.appendChild(emptyEl);

    sectionEls = collectedSections;
    refreshSearchIndex();
    applyFilter();
  }

  // Sobrescreve hooks globais chamados pelo C# de forma segura
  window.setPrimaryColor = function () {
    // Mantém a paleta oficial zinc / grafite / prata escovado definida no CSS
    try {
      document.body.style.backgroundColor = "#131316";
      document.body.style.color = "#f4f4f5";
    } catch (e) {}
  };

  var origChangeLabel = window.changeLabel;
  window.changeLabel = function (id, text) {
    try {
      var el = document.getElementById(id);
      if (el && typeof text === "string" && text.length > 0) {
        el.innerHTML = cleanLabel(text);
        refreshSearchIndex();
        return;
      }
      if (typeof origChangeLabel === "function") origChangeLabel(id, text);
    } catch (e) {}
  };

  window.changeLabelByClass = function (cls, text) {
    try {
      if (!cls || typeof text !== "string") return;
      var nodes = document.getElementsByClassName(cls);
      for (var i = 0; i < nodes.length; i++) {
        if (nodes[i].tagName === "BUTTON") continue;
        nodes[i].innerHTML = cleanLabel(text);
      }
    } catch (e) {}
  };

  window.setEnableDesable = function (id, val) {
    try {
      var enabled = String(val).toLowerCase() !== "false";
      disabledMap[id] = !enabled;
      var el = document.getElementById(id);
      if (el) {
        el.style.display = enabled ? "" : "none";
      }
      applyFilter();
    } catch (e) {}
  };

  window.wasFilterTools = function (query) {
    activeQuery = query || "";
    if (activeQuery && activeCategory !== "all") {
      activeCategory = "all";
      var chips = document.querySelectorAll(".was-chip");
      for (var i = 0; i < chips.length; i++) {
        chips[i].className = "was-chip" + (i === 0 ? " is-active" : "");
      }
    }
    applyFilter();
  };

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", build);
  } else {
    build();
  }
})();
