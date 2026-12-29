/*
 * WAS A SENDER — Núcleo local das ferramentas de convites e listas.
 * ES5 sem dependências externas; operações locais, sem requests nem navegação web.
 */
(function (root, factory) {
  var api = factory();
  if (typeof module === "object" && module.exports) module.exports = api;
  if (root) root.WasGroupToolsCore = api;
})(typeof window !== "undefined" ? window : (typeof global !== "undefined" ? global : this), function () {
  "use strict";

  var MAX_PHONE_DIGITS = 15;
  var MIN_PHONE_DIGITS = 8;

  function asString(value) {
    return value === null || value === undefined ? "" : String(value);
  }

  function fold(value) {
    return asString(value)
      .toLowerCase()
      .replace(/[áàâãä]/g, "a")
      .replace(/[éèêë]/g, "e")
      .replace(/[íìîï]/g, "i")
      .replace(/[óòôõö]/g, "o")
      .replace(/[úùûü]/g, "u")
      .replace(/ç/g, "c")
      .replace(/ñ/g, "n");
  }

  function normalizeHeader(value) {
    return fold(value).replace(/[^a-z0-9]/g, "");
  }

  function digitsOnly(value) {
    return asString(value).replace(/[^0-9]/g, "");
  }

  function normalizeSearchDomain(value) {
    var domain = asString(value).replace(/^\s+|\s+$/g, "").toLowerCase();
    domain = domain.replace(/^https?:\/\//, "").replace(/\/$/, "");
    if (domain.length > 253 || /[\/?#@:]/.test(domain)) return "";
    if (!/^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$/.test(domain)) return "";
    return domain;
  }

  function normalizeSearchTerm(value) {
    return asString(value).replace(/\s+/g, " ").replace(/^\s+|\s+$/g, "").slice(0, 120);
  }

  function buildGroupSearchQuery(domain, term) {
    var normalizedDomain = normalizeSearchDomain(domain);
    var normalizedTerm = normalizeSearchTerm(term);
    if (!normalizedDomain) throw new Error("Informe um domínio válido, como www.facebook.com.");
    if (!normalizedTerm) throw new Error("Digite o nome do grupo ou um termo de busca.");
    return "site:" + normalizedDomain + " " + normalizedTerm + " https://chat.whatsapp.com";
  }

  function buildGroupSearchUrl(domain, term, pageNumber) {
    var pageText = asString(pageNumber).replace(/^\s+|\s+$/g, "");
    if (!/^\d+$/.test(pageText)) throw new Error("A página precisa ser um número inteiro entre 1 e 99.");
    var page = parseInt(pageText, 10);
    if (isNaN(page) || page < 1 || page > 99) throw new Error("A página precisa estar entre 1 e 99.");
    var query = buildGroupSearchQuery(domain, term);
    return "https://www.google.com/search?q=" + encodeURIComponent(query) + "&num=10&start=" + ((page - 1) * 10);
  }

  function makeId(prefix, index) {
    return prefix + "-" + new Date().getTime() + "-" + index + "-" + Math.floor(Math.random() * 1000000);
  }

  function canonicalInvite(value) {
    var raw = asString(value).replace(/^\s+|\s+$/g, "");
    var match = /^(?:https?:\/\/)?(?:www\.)?chat\.whatsapp\.com\/(?:invite\/)?([a-z0-9_]{22})(?:[?#].*)?$/i.exec(raw);
    if (!match) return null;
    return {
      code: match[1],
      url: "https://chat.whatsapp.com/" + match[1]
    };
  }

  function extractInviteLinks(text) {
    var source = asString(text);
    var pattern = /https?:\/\/chat\.whatsapp\.com\/(?:invite\/)?[a-z0-9_]{22}(?![a-z0-9_])/gi;
    var found = [];
    var match;
    while ((match = pattern.exec(source)) !== null) {
      var canonical = canonicalInvite(match[0]);
      if (canonical) {
        found.push({ code: canonical.code, url: canonical.url, raw: match[0] });
      }
      if (match[0].length === 0) pattern.lastIndex++;
    }
    return found;
  }

  function validateInviteLines(text) {
    var lines = asString(text).replace(/^\uFEFF/, "").split(/\r\n|\n|\r/);
    var rows = [];
    var seen = Object.create(null);
    var valid = 0;
    var invalid = 0;
    var duplicates = 0;
    var i;

    for (i = 0; i < lines.length; i++) {
      var line = lines[i].replace(/^\s+|\s+$/g, "");
      if (!line) continue;
      var links = extractInviteLinks(line);
      if (links.length === 0) {
        var single = canonicalInvite(line);
        if (single) links = [{ code: single.code, url: single.url, raw: line }];
      }
      if (links.length === 0) {
        rows.push({ raw: line, code: "", url: "", status: "formato inválido", valid: false, duplicate: false });
        invalid++;
      } else {
        var j;
        for (j = 0; j < links.length; j++) {
          var key = links[j].code;
          var duplicate = !!seen[key];
          seen[key] = true;
          rows.push({
            raw: links[j].raw,
            code: key,
            url: links[j].url,
            status: duplicate ? "duplicado" : "formato válido",
            valid: true,
            duplicate: duplicate
          });
          if (duplicate) duplicates++;
          else valid++;
        }
      }
    }

    return { rows: rows, valid: valid, invalid: invalid, duplicates: duplicates, total: rows.length };
  }

  function detectDelimiter(text) {
    var lines = asString(text).replace(/^\uFEFF/, "").split(/\r\n|\n|\r/);
    var line = "";
    var i;
    for (i = 0; i < lines.length; i++) {
      if (lines[i].replace(/\s/g, "")) {
        line = lines[i];
        break;
      }
    }
    var candidates = [";", ",", "\t"];
    var counts = [0, 0, 0];
    var quoted = false;
    for (i = 0; i < line.length; i++) {
      var ch = line.charAt(i);
      if (ch === '"' && quoted && line.charAt(i + 1) === '"') {
        i++;
      } else if (ch === '"') {
        quoted = !quoted;
      } else if (!quoted) {
        var index = candidates.indexOf(ch);
        if (index !== -1) counts[index]++;
      }
    }
    var best = 0;
    for (i = 1; i < counts.length; i++) {
      if (counts[i] > counts[best]) best = i;
    }
    return counts[best] > 0 ? candidates[best] : ",";
  }

  function parseDelimitedRows(text) {
    var source = asString(text).replace(/^\uFEFF/, "");
    var delimiter = detectDelimiter(source);
    var rows = [];
    var row = [];
    var field = "";
    var quoted = false;
    var i;

    for (i = 0; i < source.length; i++) {
      var ch = source.charAt(i);
      if (ch === '"' && quoted && source.charAt(i + 1) === '"') {
        field += '"';
        i++;
      } else if (ch === '"') {
        quoted = !quoted;
      } else if (!quoted && ch === delimiter) {
        row.push(field.replace(/^\s+|\s+$/g, ""));
        field = "";
      } else if (!quoted && (ch === "\n" || ch === "\r")) {
        if (ch === "\r" && source.charAt(i + 1) === "\n") i++;
        row.push(field.replace(/^\s+|\s+$/g, ""));
        if (row.join("").replace(/\s/g, "") !== "") rows.push(row);
        row = [];
        field = "";
      } else {
        field += ch;
      }
    }
    if (quoted) throw new Error("O arquivo contém aspas CSV sem fechamento.");
    row.push(field.replace(/^\s+|\s+$/g, ""));
    if (row.join("").replace(/\s/g, "") !== "") rows.push(row);
    return rows;
  }

  function consentValue(value) {
    if (value === true || value === 1) return true;
    if (value === false || value === 0) return false;
    var text = normalizeHeader(value);
    if (["sim", "s", "yes", "y", "true", "1", "optin", "autorizado", "autorizada", "confirmado", "confirmada"].indexOf(text) !== -1) return true;
    if (["nao", "n", "no", "false", "0", "optout", "recusado", "recusada", "negado", "negada", "declined", "refused"].indexOf(text) !== -1) return false;
    return null;
  }

  function valueFromObject(object, names) {
    var i;
    for (i = 0; i < names.length; i++) {
      if (object[names[i]] !== undefined && object[names[i]] !== null && asString(object[names[i]]) !== "") return object[names[i]];
    }
    return "";
  }

  function objectToContact(object, index) {
    if (typeof object === "string" || typeof object === "number") object = { number: object };
    if (!object || typeof object !== "object") return null;
    var variables = object.variables && typeof object.variables === "object" ? object.variables : {};
    var rawNumber = valueFromObject(object, ["number", "numero", "phone", "phoneNumber", "phone_number", "telefone", "celular", "whatsapp", "jid"]);
    var number = digitsOnly(rawNumber);
    if (number.length < MIN_PHONE_DIGITS || number.length > MAX_PHONE_DIGITS) return null;
    var rawConsent = object.consent;
    if (rawConsent === undefined) rawConsent = object.optIn;
    if (rawConsent === undefined) rawConsent = object.optin;
    if (rawConsent === undefined) rawConsent = object.consentimento;
    var niche = valueFromObject(object, ["niche", "nicho", "category", "categoria", "segment", "segmento"]);
    if (!niche) niche = valueFromObject(variables, ["niche", "nicho", "category", "categoria", "segment", "segmento"]);
    var ddi = valueFromObject(object, ["ddi", "countryCode", "country_code", "callingCode"]);
    if (!ddi) ddi = valueFromObject(variables, ["ddi", "countryCode", "country_code", "callingCode"]);
    return {
      id: asString(object.id || makeId("contato", index)),
      number: number,
      name: asString(valueFromObject(object, ["name", "nome", "contact", "contato"]) || "Sem nome").replace(/^\s+|\s+$/g, ""),
      niche: asString(niche).replace(/^\s+|\s+$/g, ""),
      ddi: digitsOnly(ddi),
      consent: consentValue(rawConsent)
    };
  }

  function findColumn(header, names, fallback) {
    var i;
    for (i = 0; i < header.length; i++) {
      if (names.indexOf(header[i]) !== -1) return i;
    }
    return fallback;
  }

  function rowsToContacts(rows) {
    if (!rows.length) return { contacts: [], skipped: 0, duplicates: 0 };
    var header = [];
    var i;
    for (i = 0; i < rows[0].length; i++) header.push(normalizeHeader(rows[0][i]));
    var recognized = [
      "numero", "number", "phonenumber", "phone", "telefone", "celular", "whatsapp", "jid",
      "nome", "name", "nicho", "niche", "ddi", "countrycode", "consentimento", "consent", "optin", "optout"
    ];
    var hasHeader = false;
    for (i = 0; i < header.length; i++) {
      if (recognized.indexOf(header[i]) !== -1) {
        hasHeader = true;
        break;
      }
    }
    var data = hasHeader ? rows.slice(1) : rows;
    var phoneIndex = hasHeader ? findColumn(header, ["numero", "number", "phonenumber", "phone", "telefone", "celular", "whatsapp", "jid"], 0) : 0;
    var nameIndex = hasHeader ? findColumn(header, ["nome", "name", "contact", "contato"], 1) : 1;
    var nicheIndex = hasHeader ? findColumn(header, ["nicho", "niche", "category", "categoria", "segmento", "segment"], -1) : 2;
    var ddiIndex = hasHeader ? findColumn(header, ["ddi", "countrycode", "country", "callingcode"], -1) : 3;
    var consentIndex = hasHeader ? findColumn(header, ["consentimento", "consent", "optin", "optout", "autorizacao"], -1) : 4;
    var contacts = [];
    var byNumber = Object.create(null);
    var skipped = 0;
    var duplicates = 0;

    for (i = 0; i < data.length; i++) {
      var row = data[i];
      var contact = objectToContact({
        number: row[phoneIndex],
        name: row[nameIndex],
        niche: nicheIndex >= 0 ? row[nicheIndex] : "",
        ddi: ddiIndex >= 0 ? row[ddiIndex] : "",
        consent: consentIndex >= 0 ? row[consentIndex] : null
      }, i);
      if (!contact) {
        skipped++;
        continue;
      }
      if (byNumber[contact.number] !== undefined) {
        var existing = contacts[byNumber[contact.number]];
        if (existing.name === "Sem nome" && contact.name !== "Sem nome") existing.name = contact.name;
        if (!existing.niche && contact.niche) existing.niche = contact.niche;
        if (!existing.ddi && contact.ddi) existing.ddi = contact.ddi;
        if (existing.consent === null && contact.consent !== null) existing.consent = contact.consent;
        duplicates++;
      } else {
        byNumber[contact.number] = contacts.length;
        contacts.push(contact);
      }
    }
    return { contacts: contacts, skipped: skipped, duplicates: duplicates };
  }

  function locateJsonContacts(parsed) {
    if (Object.prototype.toString.call(parsed) === "[object Array]") return parsed;
    if (!parsed || typeof parsed !== "object") throw new Error("O JSON precisa conter uma lista de contatos.");
    var candidates = [
      parsed.contacts,
      parsed.items,
      parsed.data && parsed.data.contacts,
      parsed.data && parsed.data.items,
      parsed.data && parsed.data.campaigns && parsed.data.campaigns.chat && parsed.data.campaigns.chat.items,
      parsed.campaigns && parsed.campaigns.chat && parsed.campaigns.chat.items
    ];
    var i;
    for (i = 0; i < candidates.length; i++) {
      if (Object.prototype.toString.call(candidates[i]) === "[object Array]") return candidates[i];
    }
    if (valueFromObject(parsed, ["number", "numero", "phone", "telefone", "celular", "whatsapp"])) return [parsed];
    throw new Error("Não encontrei uma lista de contatos no JSON.");
  }

  function contactsFromObjects(objects) {
    var contacts = [];
    var byNumber = Object.create(null);
    var skipped = 0;
    var duplicates = 0;
    var i;
    for (i = 0; i < objects.length; i++) {
      var contact = objectToContact(objects[i], i);
      if (!contact) {
        skipped++;
        continue;
      }
      if (byNumber[contact.number] !== undefined) {
        var existing = contacts[byNumber[contact.number]];
        if (existing.name === "Sem nome" && contact.name !== "Sem nome") existing.name = contact.name;
        if (!existing.niche && contact.niche) existing.niche = contact.niche;
        if (!existing.ddi && contact.ddi) existing.ddi = contact.ddi;
        if (existing.consent === null && contact.consent !== null) existing.consent = contact.consent;
        duplicates++;
      } else {
        byNumber[contact.number] = contacts.length;
        contacts.push(contact);
      }
    }
    return { contacts: contacts, skipped: skipped, duplicates: duplicates };
  }

  function parseContacts(text, format) {
    var kind = asString(format).toLowerCase().replace(/^.*\./, "");
    var source = asString(text).replace(/^\uFEFF/, "");
    if (kind === "json") {
      var parsed;
      try {
        parsed = JSON.parse(source);
      } catch (error) {
        throw new Error("O arquivo JSON não está válido.");
      }
      return contactsFromObjects(locateJsonContacts(parsed));
    }
    if (kind !== "csv" && kind !== "txt" && kind !== "tsv") {
      throw new Error("Formato não suportado. Use CSV, TXT ou JSON.");
    }
    return rowsToContacts(parseDelimitedRows(source));
  }

  function filterContacts(contacts, filters) {
    var options = filters || {};
    var nicheQuery = fold(options.niche).replace(/^\s+|\s+$/g, "");
    var ddiQuery = digitsOnly(options.ddi);
    var onlyConsented = options.onlyConsented === true;
    var result = [];
    var i;
    for (i = 0; i < contacts.length; i++) {
      var contact = contacts[i];
      if (nicheQuery && fold(contact.niche).indexOf(nicheQuery) === -1) continue;
      if (ddiQuery) {
        var explicitDdi = digitsOnly(contact.ddi);
        var number = digitsOnly(contact.number);
        if (explicitDdi) {
          if (explicitDdi !== ddiQuery) continue;
        } else if (number.indexOf(ddiQuery) !== 0) {
          continue;
        }
      }
      if (onlyConsented && contact.consent !== true) continue;
      result.push(contact);
    }
    return result;
  }

  function rotateQueue(items, batchSize, cursor) {
    var list = items || [];
    var length = list.length;
    var size = parseInt(batchSize, 10);
    var start = parseInt(cursor, 10);
    if (isNaN(size) || size < 1) size = 1;
    if (isNaN(start) || start < 0) start = 0;
    if (!length) return { batch: [], cursor: 0, total: 0 };
    if (size > length) size = length;
    start = start % length;
    var batch = [];
    var i;
    for (i = 0; i < size; i++) batch.push(list[(start + i) % length]);
    return { batch: batch, cursor: (start + size) % length, total: length };
  }

  function csvCell(value) {
    var cell = asString(value);
    if (/^\s*[=+\-@]/.test(cell)) cell = "'" + cell;
    return '"' + cell.replace(/"/g, '""') + '"';
  }

  function wasBackup(records) {
    var contacts = [];
    var ids = [];
    var i;
    for (i = 0; i < records.length; i++) {
      var item = records[i];
      var id = asString(item.id || makeId("contato", i));
      ids.push(id);
      contacts.push({
        id: id,
        number: digitsOnly(item.number),
        name: asString(item.name || "Sem nome"),
        consent: item.consent === true,
        optIn: item.consent === true,
        variables: {
          nicho: asString(item.niche),
          ddi: digitsOnly(item.ddi)
        }
      });
    }
    function emptyCampaign(items, selected) {
      var messages = [];
      var i;
      for (i = 0; i < 5; i++) messages.push({ text: "", poll: { question: "", options: [] } });
      return {
        items: items,
        selected: selected,
        activeMessage: 0,
        messages: messages,
        attachment: { type: "image", name: "", caption: "", mime: "", dataUrl: "" },
        delays: { min: 8, max: 15, batch: 15, pause: 60 }
      };
    }
    return {
      app: "WAS A SENDER",
      format: "was-backup",
      version: 1,
      exportedAt: new Date().toISOString(),
      data: {
        screen: "chat",
        lastSend: "chat",
        zoom: 100,
        toolFilter: "all",
        toolSearch: "",
        contactSearch: "",
        campaigns: {
          chat: emptyCampaign(contacts, ids),
          groups: emptyCampaign([], [])
        },
        activeTools: [],
        scheduled: [],
        accounts: [],
        preferences: { backgroundWorker: true, language: "pt-BR" }
      },
      contacts: contacts
    };
  }

  function serializeContacts(records, format) {
    var list = records || [];
    var kind = asString(format).toLowerCase();
    var i;
    if (kind === "txt") {
      var lines = [];
      for (i = 0; i < list.length; i++) lines.push(digitsOnly(list[i].number));
      return lines.join("\r\n") + (lines.length ? "\r\n" : "");
    }
    if (kind === "json") return JSON.stringify(wasBackup(list), null, 2);
    if (kind !== "csv") throw new Error("Formato de exportação não suportado.");
    var rows = [["numero", "nome", "consentimento", "nicho", "ddi"]];
    for (i = 0; i < list.length; i++) {
      rows.push([
        digitsOnly(list[i].number),
        asString(list[i].name || "Sem nome"),
        list[i].consent === true ? "sim" : (list[i].consent === false ? "nao" : "pendente"),
        asString(list[i].niche),
        digitsOnly(list[i].ddi)
      ]);
    }
    var csv = [];
    for (i = 0; i < rows.length; i++) {
      var cells = [];
      var j;
      for (j = 0; j < rows[i].length; j++) cells.push(csvCell(rows[i][j]));
      csv.push(cells.join(";"));
    }
    return "\uFEFF" + csv.join("\r\n") + "\r\n";
  }

  return {
    version: 1,
    fold: fold,
    normalizeHeader: normalizeHeader,
    digitsOnly: digitsOnly,
    normalizeSearchDomain: normalizeSearchDomain,
    normalizeSearchTerm: normalizeSearchTerm,
    buildGroupSearchQuery: buildGroupSearchQuery,
    buildGroupSearchUrl: buildGroupSearchUrl,
    canonicalInvite: canonicalInvite,
    extractInviteLinks: extractInviteLinks,
    validateInviteLines: validateInviteLines,
    parseDelimitedRows: parseDelimitedRows,
    parseContacts: parseContacts,
    filterContacts: filterContacts,
    rotateQueue: rotateQueue,
    serializeContacts: serializeContacts
  };
});
