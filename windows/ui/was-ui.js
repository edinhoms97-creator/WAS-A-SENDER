/* WAS A SENDER — camada de interface do HelpDocs.
   ES5 puro (motor legado). Não cria dados: todo número exibido vem do aplicativo
   (ponte COM) ou da própria página. As 20 ferramentas continuam sendo os elementos
   originais, apenas reposicionados e reestilizados. */
(function () {
    'use strict';

    var SUPPORT_NUMBER = '5511977888609';
    var SUPPORT_MAIL = 'smartmacro77@gmail.com';
    var ERRORS = [];
    window.__wasUiErrors = ERRORS;
    window.__wasUiReady = false;

    var STATE = {
        view: 'tools',
        settings: { folder: '', restoreLastView: true, includeSettingsInLog: true },
        settingsSource: 'padrão',
        status: null,
        rows: [],
        zoom: 100,
        modalOpen: false
    };

    function report(error) {
        var message = error && error.message ? error.message : String(error);
        if (ERRORS.length < 40) ERRORS.push(message);
    }

    function $(id) { return document.getElementById(id); }
    function make(tag, cls, text) {
        var node = document.createElement(tag);
        if (cls) node.className = cls;
        if (text !== undefined && text !== null) node.appendChild(document.createTextNode(String(text)));
        return node;
    }
    function on(node, type, handler) {
        if (!node) return;
        if (node.addEventListener) node.addEventListener(type, handler, false);
        else node.attachEvent('on' + type, handler);
    }
    function clear(node) { while (node && node.firstChild) node.removeChild(node.firstChild); }
    function esc(value) {
        return String(value === undefined || value === null ? '' : value)
            .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
    }

    /* ---------- ponte com o aplicativo real ---------- */
    function bridge() {
        try {
            if (window.__wasBridgeOverride) return window.__wasBridgeOverride;
            if (window.external && typeof window.external.Invoke === 'function') return window.external;
        } catch (error) { /* no host object */ }
        return null;
    }
    function call(command, payload) {
        var host = bridge();
        if (!host) return { ok: false, error: 'O aplicativo não expôs a ponte de integração.' };
        try {
            var raw = host.Invoke(command, payload === undefined || payload === null ? '' : String(payload));
            if (raw === undefined || raw === null || raw === '') return { ok: false, error: 'Resposta vazia do aplicativo.' };
            return JSON.parse(String(raw));
        } catch (error) {
            return { ok: false, error: error && error.message ? error.message : String(error) };
        }
    }

    /* ---------- aviso flutuante ---------- */
    var toastTimer = null;
    function toast(message) {
        var box = $('wasToast');
        if (!box) return;
        box.innerHTML = esc(message);
        box.className = 'was-toast was-open';
        if (toastTimer) clearTimeout(toastTimer);
        toastTimer = setTimeout(function () { box.className = 'was-toast'; }, 2600);
    }

    /* ---------- modal ---------- */
    function closeModal() {
        var back = $('wasBack');
        if (!back) return;
        back.className = 'was-back';
        STATE.modalOpen = false;
        var body = $('wasModalBody');
        if (body) clear(body);
    }
    function openModal(title, builder, narrow) {
        var back = $('wasBack');
        var modal = $('wasModal');
        var body = $('wasModalBody');
        if (!back || !modal || !body) return null;
        $('wasModalTitle').innerHTML = esc(title);
        modal.className = 'was-modal' + (narrow ? ' was-modal-narrow' : '');
        clear(body);
        if (typeof builder === 'function') builder(body);
        back.className = 'was-back was-open';
        STATE.modalOpen = true;
        return body;
    }
    function modalFooter(container, buttons) {
        var foot = make('div', 'was-modal-foot');
        for (var i = 0; i < buttons.length; i++) {
            (function (definition) {
                var button = make('button', 'was-btn ' + (definition.cls || 'was-btn-dark'), definition.label);
                button.type = 'button';
                on(button, 'click', function () { definition.action(); });
                foot.appendChild(button);
            })(buttons[i]);
        }
        container.appendChild(foot);
        return foot;
    }

    /* ---------- utilidades ---------- */
    function switchRow(label, checked, handler) {
        var row = make('div', 'was-switch-row');
        var toggle = make('span', 'was-switch' + (checked ? ' was-on' : ''));
        toggle.appendChild(make('i'));
        var text = make('span', 'was-switch-label', label);
        row.appendChild(toggle);
        row.appendChild(text);
        on(row, 'click', function () {
            var active = toggle.className.indexOf('was-on') >= 0;
            toggle.className = 'was-switch' + (active ? '' : ' was-on');
            if (handler) handler(!active);
        });
        return row;
    }

    function copyText(text, okMessage) {
        var result = call('clipboard.copy', text);
        if (result.ok) { toast(okMessage || 'Copiado!'); return; }
        try {
            var area = document.createElement('textarea');
            area.value = text;
            area.style.position = 'absolute';
            area.style.left = '-2000px';
            document.body.appendChild(area);
            area.select();
            document.execCommand('copy');
            document.body.removeChild(area);
            toast(okMessage || 'Copiado!');
        } catch (error) {
            toast('Não foi possível copiar: ' + (error.message || error));
        }
    }

    function openUrl(url) {
        var result = call('open.url', url);
        if (!result.ok) { try { window.open(url, '_blank'); } catch (error) { report(error); } }
        else toast('Abrindo o WhatsApp…');
    }

    function storage() {
        try { return (window.localStorage && typeof window.localStorage.getItem === 'function') ? window.localStorage : null; }
        catch (error) { return null; }
    }

    function settingsSave() {
        var payload = JSON.stringify(STATE.settings);
        var result = call('settings.save', payload);
        if (result.ok) {
            STATE.settingsSource = result.path || 'arquivo do aplicativo';
            toast('Configurações salvas');
            return true;
        }
        var local = storage();
        if (local) { try { local.setItem('wasUiSettings', payload); STATE.settingsSource = 'navegador local'; toast('Configurações salvas'); return true; } catch (error) { report(error); } }
        toast('Não foi possível salvar: ' + (result.error || 'armazenamento indisponível'));
        return false;
    }

    function settingsLoad() {
        var result = call('settings.load');
        var raw = null;
        if (result.ok && result.json) { raw = result.json; STATE.settingsSource = result.path || 'arquivo do aplicativo'; }
        else {
            var local = storage();
            if (local) { try { raw = local.getItem('wasUiSettings'); if (raw) STATE.settingsSource = 'navegador local'; } catch (error) { report(error); } }
        }
        if (!raw) return;
        try {
            var parsed = JSON.parse(raw);
            for (var key in parsed) {
                if (parsed.hasOwnProperty(key) && typeof STATE.settings[key] !== 'undefined') STATE.settings[key] = parsed[key];
            }
        } catch (error) { report(error); }
    }

    function refreshStatus(callback) {
        var result = call('status');
        if (result.ok) STATE.status = result;
        else STATE.status = null;
        if (callback) callback(STATE.status);
        return STATE.status;
    }

    function logPayload() {
        return JSON.stringify({
            view: STATE.view,
            zoom: STATE.zoom,
            settings: STATE.settings,
            pageErrors: ERRORS,
            browser: navigator.userAgent,
            page: String(window.location.href),
            generatedAt: new Date().toISOString()
        });
    }

    function exportLog() {
        var result = call('log.export', logPayload());
        if (result.ok) { toast('Log exportado: ' + (result.path || 'arquivo salvo')); return; }
        var text = [
            'WAS A SENDER - Log de diagnostico',
            'Gerado em: ' + new Date().toLocaleString(),
            'Pagina: ' + window.location.href,
            'Navegador: ' + navigator.userAgent,
            'Tela: ' + STATE.view + ' (zoom ' + STATE.zoom + '%)',
            'Configuracoes: ' + JSON.stringify(STATE.settings),
            'Ponte com o aplicativo: ' + (bridge() ? 'ativa' : 'indisponivel'),
            'Erros da interface: ' + (ERRORS.length ? ERRORS.join(' | ') : 'nenhum'),
            '',
            'Falha ao salvar pelo aplicativo: ' + (result.error || 'desconhecida')
        ].join('\r\n');
        try {
            var blob = new Blob([text], { type: 'text/plain;charset=utf-8' });
            if (window.navigator && window.navigator.msSaveBlob) {
                window.navigator.msSaveBlob(blob, 'was_a_sender_log.txt');
                toast('Log exportado pelo navegador');
            } else {
                var link = document.createElement('a');
                link.href = URL.createObjectURL(blob);
                link.download = 'was_a_sender_log.txt';
                link.click();
                toast('Log exportado');
            }
        } catch (error) { report(error); toast('Exportação indisponível'); }
    }

    /* ---------- telas ---------- */
    function buildSupportView(root) {
        var screen = make('div', 'was-screen');
        screen.id = 'wasSupportView';

        var cols = make('div', 'was-cols');
        var left = make('div', 'was-card was-col was-col-2');
        left.appendChild(make('h3', null, 'Atendimento via WhatsApp'));
        left.appendChild(make('div', 'was-sub', 'Escaneie o QR Code abaixo ou adicione o número para iniciar o atendimento'));
        var qr = make('div', 'was-qr');
        var image = document.createElement('img');
        image.src = 'images/was-ui/support-qr.png';
        image.alt = 'QR Code do atendimento WAS A SENDER';
        qr.appendChild(image);
        left.appendChild(qr);
        left.appendChild(make('div', 'was-num', SUPPORT_NUMBER));
        var actions = make('div', 'was-support-actions');
        var copyNumber = make('button', 'was-btn was-btn-soft was-btn-sm', 'COPIAR NÚMERO');
        copyNumber.type = 'button';
        on(copyNumber, 'click', function () { copyText(SUPPORT_NUMBER, 'Número copiado!'); });
        var openWhats = make('button', 'was-btn was-btn-soft was-btn-sm', 'ABRIR NO WHATSAPP');
        openWhats.type = 'button';
        on(openWhats, 'click', function () { openUrl('https://wa.me/' + SUPPORT_NUMBER); });
        actions.appendChild(copyNumber);
        actions.appendChild(openWhats);
        left.appendChild(actions);

        var right = make('div', 'was-card was-col was-col-2-last');
        right.appendChild(make('h3', null, 'Suporte por E-mail'));
        right.appendChild(make('div', 'was-sub', 'Para dúvidas complexas, envio de logs, sugestões ou relatórios'));
        right.appendChild(make('div', 'was-mail', SUPPORT_MAIL));
        var mailActions = make('div', 'was-support-actions');
        var copyMail = make('button', 'was-btn was-btn-soft was-btn-sm', 'COPIAR E-MAIL');
        copyMail.type = 'button';
        on(copyMail, 'click', function () { copyText(SUPPORT_MAIL, 'E-mail copiado!'); });
        mailActions.appendChild(copyMail);
        right.appendChild(mailActions);
        right.appendChild(make('div', 'was-sep'));
        var hoursTitle = make('div', null, 'Horário de Atendimento');
        hoursTitle.style.cssText = 'font-size:14px;font-weight:600;color:#fff;line-height:19px';
        right.appendChild(hoursTitle);
        right.appendChild(make('div', 'was-hours', 'Segunda a Sexta: 09:00 às 18:00'));
        right.appendChild(make('div', 'was-hours', 'Sábado: 09:00 às 13:00'));
        right.appendChild(make('div', 'was-sub', 'Respostas em até 24 horas úteis.'));

        cols.appendChild(left);
        cols.appendChild(right);
        screen.appendChild(cols);

        var diag = make('div', 'was-card');
        diag.appendChild(make('h3', null, 'Informações de Diagnóstico e Dicas úteis'));
        var hint = make('div', 'was-sub', 'Dica de Suporte: sempre envie prints das telas e o arquivo de log (.txt) gerado pelo botão abaixo para agilizar o atendimento.');
        diag.appendChild(hint);
        var pill = make('div', 'was-pill');
        pill.id = 'wasSupportPill';
        pill.innerHTML = 'Versão do software: <b>—</b> • Licença: <b>—</b> • Sistema: <b>—</b>';
        diag.appendChild(pill);
        var buttons = make('div', null);
        buttons.style.marginTop = '12px';
        var exportButton = make('button', 'was-btn was-btn-dark was-btn-sm', 'EXPORTAR LOG DE ERROS');
        exportButton.type = 'button';
        on(exportButton, 'click', exportLog);
        var dataButton = make('button', 'was-btn was-btn-dark was-btn-sm', 'ABRIR PASTA DE DADOS');
        dataButton.type = 'button';
        dataButton.style.marginLeft = '8px';
        on(dataButton, 'click', function () {
            var result = call('open.datafolder');
            if (!result.ok) toast(result.error || 'Pasta de dados indisponível');
        });
        buttons.appendChild(exportButton);
        buttons.appendChild(dataButton);
        diag.appendChild(buttons);
        screen.appendChild(diag);

        root.appendChild(screen);
        return screen;
    }

    function fillSupport(status) {
        var pill = $('wasSupportPill');
        if (!pill) return;
        var version = status && status.version ? status.version : '—';
        var license = status && status.license ? status.license : '—';
        var system = status && status.os ? status.os : (navigator.platform || '—');
        pill.innerHTML = 'Versão do software: <b>' + esc(version) + '</b> • Licença: <b>' + esc(license) +
            '</b> • Sistema: <b>' + esc(system) + '</b>';
    }

    function buildSettingsView(root) {
        var screen = make('div', 'was-screen');
        screen.id = 'wasSettingsView';

        var cols = make('div', 'was-cols');

        var leftCol = make('div', 'was-col was-col-2');
        var general = make('div', 'was-card');
        general.appendChild(make('h3', null, 'Preferências Gerais'));
        general.appendChild(make('span', 'was-lbl', 'Pasta padrão para relatórios, logs e anexos exportados'));
        var folderRow = make('div', 'was-row');
        var folderInput = document.createElement('input');
        folderInput.className = 'was-inp';
        folderInput.id = 'wasFolder';
        folderInput.type = 'text';
        folderInput.readOnly = true;
        folderInput.value = STATE.settings.folder || '';
        var changeFolder = make('button', 'was-btn was-btn-green was-btn-sm', 'ALTERAR PASTA');
        changeFolder.type = 'button';
        on(changeFolder, 'click', function () {
            var result = call('folder.pick', STATE.settings.folder || '');
            if (result.ok && result.path) {
                STATE.settings.folder = result.path;
                folderInput.value = result.path;
                toast('Pasta padrão alterada');
            } else if (!result.ok && result.error) toast(result.error);
        });
        folderRow.appendChild(folderInput);
        folderRow.appendChild(changeFolder);
        general.appendChild(folderRow);
        general.appendChild(switchRow('Incluir as configurações no log exportado', STATE.settings.includeSettingsInLog, function (value) {
            STATE.settings.includeSettingsInLog = value;
        }));
        general.appendChild(switchRow('Reabrir a última tela ao iniciar', STATE.settings.restoreLastView, function (value) {
            STATE.settings.restoreLastView = value;
        }));
        leftCol.appendChild(general);

        var session = make('div', 'was-card');
        session.appendChild(make('h3', null, 'Sessões e Conexão'));
        var sessionList = make('div', null);
        sessionList.id = 'wasSessionList';
        session.appendChild(sessionList);
        var refreshSession = make('button', 'was-btn was-btn-soft was-btn-sm', 'REVALIDAR TODAS AS CONTAS');
        refreshSession.type = 'button';
        refreshSession.style.marginTop = '10px';
        on(refreshSession, 'click', function () {
            toast('Consultando o aplicativo…');
            refreshStatus(function () { fillSettings(STATE.status); fillSupport(STATE.status); toast('Sessões atualizadas'); });
        });
        session.appendChild(refreshSession);
        leftCol.appendChild(session);
        cols.appendChild(leftCol);

        var rightCol = make('div', 'was-col was-col-2-last');
        var diagnostics = make('div', 'was-card');
        diagnostics.appendChild(make('h3', null, 'Segurança de Envio e Diagnóstico'));
        diagnostics.appendChild(make('div', 'was-sub', 'Dados lidos do aplicativo em execução. Nada é estimado.'));
        var table = make('table', 'was-table');
        table.id = 'wasDiagTable';
        diagnostics.appendChild(table);
        var diagButtons = make('div', null);
        diagButtons.style.marginTop = '12px';
        var openData = make('button', 'was-btn was-btn-dark was-btn-sm', 'ABRIR PASTA DE DADOS');
        openData.type = 'button';
        on(openData, 'click', function () {
            var result = call('open.datafolder');
            if (!result.ok) toast(result.error || 'Pasta indisponível');
        });
        var clearCache = make('button', 'was-btn was-btn-dark was-btn-sm', 'LIMPAR CACHE DA INTERFACE');
        clearCache.type = 'button';
        clearCache.style.marginLeft = '8px';
        on(clearCache, 'click', function () {
            var result = call('cache.clear', 'ui');
            if (result.ok) toast('Cache limpo: ' + (result.freed || '0 KB') + ' liberados');
            else toast(result.error || 'Não foi possível limpar');
        });
        diagButtons.appendChild(openData);
        diagButtons.appendChild(clearCache);
        diagnostics.appendChild(diagButtons);
        rightCol.appendChild(diagnostics);

        var footer = make('div', 'was-card');
        footer.appendChild(make('div', 'was-sub', 'Origem das configurações: ' + STATE.settingsSource));
        var footerRow = make('div', null);
        var save = make('button', 'was-btn was-btn-green', 'SALVAR CONFIGURAÇÕES');
        save.type = 'button';
        on(save, 'click', function () { settingsSave(); fillSettings(STATE.status); });
        var reset = make('button', 'was-btn was-btn-dark', 'RESTAURAR PADRÕES');
        reset.type = 'button';
        reset.style.marginLeft = '8px';
        on(reset, 'click', function () {
            STATE.settings.folder = '';
            STATE.settings.includeSettingsInLog = true;
            STATE.settings.restoreLastView = true;
            var input = $('wasFolder');
            if (input) input.value = '';
            settingsSave();
            toast('Padrões restaurados');
        });
        footerRow.appendChild(save);
        footerRow.appendChild(reset);
        footer.appendChild(footerRow);
        rightCol.appendChild(footer);
        cols.appendChild(rightCol);

        screen.appendChild(cols);
        root.appendChild(screen);
        return screen;
    }

    function fillSettings(status) {
        var list = $('wasSessionList');
        if (list) {
            clear(list);
            var browsers = status && status.browsers ? status.browsers : [];
            if (!browsers.length) {
                list.appendChild(make('div', 'was-empty', 'Nenhuma janela do navegador integrado foi encontrada neste momento.'));
            } else {
                for (var i = 0; i < browsers.length; i++) {
                    (function (entry, index) {
                        var item = make('div', 'was-list-item');
                        item.appendChild(make('b', null, entry.title || 'Navegador integrado'));
                        item.appendChild(make('span', null, entry.visible ? 'Janela aberta no aplicativo' : 'Janela minimizada no aplicativo'));
                        var focus = make('button', 'was-btn was-btn-soft was-btn-sm', 'IR PARA A JANELA');
                        focus.type = 'button';
                        on(focus, 'click', function () {
                            var result = call('window.focus', String(index));
                            if (!result.ok) toast(result.error || 'Janela indisponível');
                        });
                        item.appendChild(focus);
                        list.appendChild(item);
                    })(browsers[i], i);
                }
            }
        }
        var table = $('wasDiagTable');
        if (table) {
            clear(table);
            var header = make('tr');
            header.appendChild(make('th', null, 'Item'));
            header.appendChild(make('th', null, 'Valor real'));
            table.appendChild(header);
            var rows = [
                ['Versão', status && status.version],
                ['Licença', status && status.license],
                ['Sistema operacional', status && status.os],
                ['Runtime .NET', status && status.dotnet],
                ['Executável', status && status.exe],
                ['Pasta de dados', status && status.dataFolder],
                ['Configurações', STATE.settingsSource],
                ['Pasta padrão', STATE.settings.folder || 'não definida']
            ];
            for (var r = 0; r < rows.length; r++) {
                var row = make('tr');
                row.appendChild(make('td', null, rows[r][0]));
                var value = rows[r][1];
                var cell = make('td', 'was-mono', value === undefined || value === null || value === '' ? '—' : String(value));
                row.appendChild(cell);
                table.appendChild(row);
            }
        }
    }

    /* ---------- contas / navegador ---------- */
    function openAccounts() {
        openModal('Contas e navegador integrado', function (body) {
            body.appendChild(make('div', 'was-lbl', 'Janelas reais do aplicativo'));
            var holder = make('div');
            holder.id = 'wasAccountsList';
            body.appendChild(holder);
            var note = make('div', 'was-sub', 'Para conectar outra conta, use o botão de navegador do próprio aplicativo e escaneie o QR Code do WhatsApp Web na janela do Chromium. O WAS A SENDER mantém a sessão original.');
            note.style.marginTop = '10px';
            body.appendChild(note);
            modalFooter(body, [
                { label: 'ATUALIZAR', action: function () {
                    refreshStatus(function (status) { fillAccounts(status); toast('Lista atualizada'); });
                } },
                { label: 'FECHAR', cls: 'was-btn-dark', action: closeModal }
            ]);
            refreshStatus(function (status) { fillAccounts(status); });
        }, true);
    }
    function fillAccounts(status) {
        var holder = $('wasAccountsList');
        if (!holder) return;
        clear(holder);
        var browsers = status && status.browsers ? status.browsers : [];
        if (!browsers.length) {
            holder.appendChild(make('div', 'was-empty', 'O aplicativo não informou janelas de navegador abertas.'));
            return;
        }
        for (var i = 0; i < browsers.length; i++) {
            (function (entry, index) {
                var item = make('div', 'was-list-item');
                item.appendChild(make('b', null, entry.title || 'Navegador integrado'));
                item.appendChild(make('span', null, 'Processo ' + (entry.process || '—') + ' • ' + (entry.visible ? 'visível' : 'minimizada')));
                var focus = make('button', 'was-btn was-btn-soft was-btn-sm', 'ABRIR');
                focus.type = 'button';
                on(focus, 'click', function () {
                    var result = call('window.focus', String(index));
                    if (!result.ok) toast(result.error || 'Janela indisponível');
                });
                item.appendChild(focus);
                holder.appendChild(item);
            })(browsers[i], i);
        }
    }

    /* ---------- montagem ---------- */
    function headerText(text, fallback) {
        var clean = (text || '').replace(/\s+/g, ' ').replace(/^[\s.:\-]+|[\s.:\-]+$/g, '');
        return clean.length ? clean : fallback;
    }

    function build() {
        if ($('wasRoot')) return true;
        var original = document.querySelector('.mainsection');
        if (!original) return false;
        var cards = original.getElementsByTagName('div');
        var boxes = 0;
        for (var i = 0; i < cards.length; i++) if (cards[i].id && cards[i].id.indexOf('Box_') === 0) boxes++;
        if (boxes === 0) return false;

        var parent = original.parentNode;
        var root = make('div');
        root.id = 'wasRoot';

        var headerRow = make('div', 'was-hdr-row');
        var header = make('div', 'was-hdr');
        header.appendChild(make('h1', null, 'Ferramentas'));
        header.appendChild(make('p', null, 'Acesse extratores de dados, ferramentas de grupo, automações e geração de leads'));
        var headerActions = make('div', 'was-hdr-actions');
        var accountsButton = make('button', 'was-btn was-btn-dark was-btn-sm', 'CONTAS E NAVEGADOR');
        accountsButton.type = 'button';
        on(accountsButton, 'click', openAccounts);
        var settingsButton = make('button', 'was-btn was-btn-dark was-btn-sm', 'CONFIGURAÇÕES');
        settingsButton.type = 'button';
        settingsButton.style.marginLeft = '6px';
        on(settingsButton, 'click', function () { showView('settings'); });
        var supportButton = make('button', 'was-btn was-btn-dark was-btn-sm', 'SUPORTE');
        supportButton.type = 'button';
        supportButton.style.marginLeft = '6px';
        on(supportButton, 'click', function () { showView('support'); });
        headerActions.appendChild(accountsButton);
        headerActions.appendChild(settingsButton);
        headerActions.appendChild(supportButton);
        headerRow.appendChild(header);
        headerRow.appendChild(headerActions);
        root.appendChild(headerRow);

        var toolbar = make('div', 'was-toolbar');
        var leftTools = make('div', 'was-toolbar-left');
        leftTools.id = 'wasChips';
        var rightTools = make('div', 'was-toolbar-right');
        rightTools.id = 'wasZoomBar';
        toolbar.appendChild(leftTools);
        toolbar.appendChild(rightTools);
        root.appendChild(toolbar);

        var toolsScreen = make('div', 'was-screen was-current');
        toolsScreen.id = 'wasToolsView';
        var scroll = make('div', 'was-scroll');
        scroll.id = 'wasToolsScroll';
        toolsScreen.appendChild(scroll);
        root.appendChild(toolsScreen);

        var settingsScreen = buildSettingsView(root);
        var supportScreen = buildSupportView(root);

        var back = make('div', 'was-back');
        back.id = 'wasBack';
        var modal = make('div', 'was-modal');
        modal.id = 'wasModal';
        var closeButton = make('button', 'was-modal-close', '✕');
        closeButton.type = 'button';
        on(closeButton, 'click', closeModal);
        modal.appendChild(closeButton);
        var title = make('h3');
        title.id = 'wasModalTitle';
        modal.appendChild(title);
        var body = make('div', 'was-modal-body');
        body.id = 'wasModalBody';
        modal.appendChild(body);
        back.appendChild(modal);
        root.appendChild(back);
        on(back, 'click', function (event) {
            var target = event.target || event.srcElement;
            if (target === back) closeModal();
        });

        var toastBox = make('div', 'was-toast');
        toastBox.id = 'wasToast';
        root.appendChild(toastBox);

        parent.insertBefore(root, original);
        scroll.appendChild(original);
        // The original grid is absolutely positioned inside the legacy page; inside the
        // new screen it must follow the normal flow, below the header and the sections.
        original.style.position = 'static';
        original.style.top = 'auto';
        original.style.left = 'auto';
        original.style.width = '100%';
        original.style.padding = '0';
        original.style.margin = '0';

        try { prepareCards(); } catch (error) { report(error); }

        STATE.rows = [];
        var children = original.children || [];
        for (var c = 0; c < children.length; c++) {
            var child = children[c];
            if (child.tagName !== 'DIV') continue;
            var heading = child.getElementsByTagName('h5');
            if (!heading.length) continue;
            STATE.rows.push(child);
            addSectionSpacing(child);
        }
        try { buildChips(); } catch (error) { report(error); }
        try { buildZoom(); } catch (error) { report(error); }
        try { wireCards(); } catch (error) { report(error); }
        showView(STATE.settings.restoreLastView && lastView() === 'settings' ? 'settings' : 'tools', true);
        fillSupport(STATE.status);
        fillSettings(STATE.status);
        return !!(settingsScreen && supportScreen);
    }

    var TOOL_ORDER = [
        'Box_GetGroupMembers', 'Box_ContactListGrabber', 'Box_GrabActiveGroupMembers', 'Box_GrabChatList', 'Box_PollReport',
        'Box_GetWhatsAppGroupLinksfromweb', 'Box_AutoGroupJoiner', 'Box_BulkAddGroupMembers', 'Box_GroupFinder', 'Box_BulkGroupGenerator',
        'Box_WhatsAppAutoreplyBot', 'Box_WhatsAppNumberFilter', 'Box_WhatsAppWarmer', 'Box_WhatsAppWarmerGroup', 'Box_GoogleContactCSVGenerator',
        'Box_GoogleMagDataExtractor', 'Box_WebsiteEmailMobileExtractor', 'Box_SocialMediaExtractor', 'Box_GroupLinkVerify', 'Box_Scheduler'
    ];

    // Move the original nodes (never copies) so the four sections follow the approved
    // order, keeping identifiers, handlers and data attached to each real action.
    function prepareCards() {
        var csv = $('Box_GoogleContactCSVGenerator');
        var automation = $('Box_WhatsAppWarmerGroup');
        var verify = $('Box_GroupLinkVerify');
        var scheduler = $('Box_Scheduler');
        var social = $('Box_SocialMediaExtractor');
        if (!csv || !automation || !verify || !scheduler || !social) return;
        if (!automation.parentNode || !social.parentNode) return;
        automation.parentNode.appendChild(csv);
        social.parentNode.appendChild(verify);
        social.parentNode.appendChild(scheduler);
        for (var i = 0; i < TOOL_ORDER.length; i++) {
            var box = $(TOOL_ORDER[i]);
            if (!box) continue;
            var images = box.getElementsByTagName('img');
            if (!images.length) continue;
            var image = images[0];
            if (image.getAttribute('data-was-icon') === '1') continue;
            image.setAttribute('data-original-src', image.getAttribute('src') || '');
            image.onerror = function () {
                this.onerror = null;
                this.src = this.getAttribute('data-original-src');
            };
            image.src = 'images/was-tools/t' + (i + 1) + '.png';
            image.setAttribute('data-was-icon', '1');
        }
    }

    function addSectionSpacing(row) {
        row.style.margin = '0 0 2px 0';
    }

    function buildChips() {
        var holder = $('wasChips');
        if (!holder) return;
        clear(holder);
        for (var i = 0; i < STATE.rows.length; i++) {
            (function (index) {
                var heading = STATE.rows[index].getElementsByTagName('h5')[0];
                var raw = heading ? (heading.textContent || heading.innerText || '') : '';
                var label = headerText(raw, 'Seção ' + (index + 1));
                var chip = make('button', 'was-chip' + (index === 0 ? ' was-on' : ''), label);
                chip.type = 'button';
                on(chip, 'click', function () {
                    var row = STATE.rows[index];
                    if (!row) return;
                    if (row.scrollIntoView) row.scrollIntoView(true);
                    highlightChip(index);
                });
                holder.appendChild(chip);
            })(i);
        }
    }
    function highlightChip(index) {
        var holder = $('wasChips');
        if (!holder) return;
        for (var i = 0; i < holder.children.length; i++) {
            holder.children[i].className = 'was-chip' + (i === index ? ' was-on' : '');
        }
    }

    function buildZoom() {
        var holder = $('wasZoomBar');
        if (!holder) return;
        clear(holder);
        var box = make('div', 'was-zoom');
        box.appendChild(make('span', null, 'Zoom: '));
        var out = make('button', null, '−');
        out.type = 'button';
        out.title = 'Diminuir';
        on(out, 'click', function () { setZoom(STATE.zoom - 10); });
        var value = make('span', 'was-zoom-val', '100%');
        value.id = 'wasZoomValue';
        var inButton = make('button', null, '+');
        inButton.type = 'button';
        inButton.title = 'Aumentar';
        on(inButton, 'click', function () { setZoom(STATE.zoom + 10); });
        box.appendChild(out);
        box.appendChild(value);
        box.appendChild(inButton);
        holder.appendChild(box);
        var reset = make('button', 'was-btn was-btn-dark was-btn-sm', 'REDEFINIR');
        reset.type = 'button';
        reset.style.marginLeft = '6px';
        on(reset, 'click', function () { setZoom(100); });
        holder.appendChild(reset);
        setZoom(100);
    }

    function setZoom(value) {
        if (value < 50) value = 50;
        if (value > 150) value = 150;
        STATE.zoom = value;
        var grid = document.querySelector('.mainsection');
        if (grid && grid.style) grid.style.zoom = (value / 100);
        var label = $('wasZoomValue');
        if (label) label.innerHTML = value + '%';
    }

    function wireCards() {
        var boxes = document.querySelectorAll('[id^="Box_"]');
        for (var i = 0; i < boxes.length; i++) {
            (function (box) {
                var buttons = box.getElementsByTagName('button');
                if (!buttons.length) return;
                var real = buttons[0];
                on(box, 'click', function (event) {
                    var target = event.target || event.srcElement;
                    if (target === real) return;
                    if (real.click) real.click();
                });
                if (real.title === '' || !real.title) real.title = 'Executar esta ferramenta';
                box.setAttribute('data-was-card', '1');
                real.setAttribute('data-was-action', '1');
            })(boxes[i]);
        }
    }

    function showView(view, silent) {
        STATE.view = view;
        var map = { tools: 'wasToolsView', settings: 'wasSettingsView', support: 'wasSupportView' };
        for (var key in map) {
            if (!map.hasOwnProperty(key)) continue;
            var screen = $(map[key]);
            if (!screen) continue;
            screen.className = 'was-screen' + (key === view ? ' was-current' : '');
        }
        var chips = $('wasChips'), zoom = $('wasZoomBar');
        if (chips) chips.style.visibility = view === 'tools' ? 'visible' : 'hidden';
        if (zoom) zoom.style.visibility = view === 'tools' ? 'visible' : 'hidden';
        closeModal();
        var local = storage();
        if (local) { try { if (STATE.settings.restoreLastView) local.setItem('wasUiView', view); } catch (error) { /* armazenamento opcional */ } }
        if (!silent) {
            if (view === 'settings') { refreshStatus(function (status) { fillSettings(status); }); }
            if (view === 'support') { refreshStatus(function (status) { fillSupport(status); }); }
        }
    }
    function lastView() {
        var local = storage();
        if (!local) return 'tools';
        try { return local.getItem('wasUiView') || 'tools'; } catch (error) { return 'tools'; }
    }

    /* ---------- rolagem: destaca a seção visível ---------- */
    function spy() {
        try {
            if (STATE.view !== 'tools' || !STATE.rows.length) return;
            var line = 150;
            var active = 0;
            for (var i = 0; i < STATE.rows.length; i++) {
                var rect = STATE.rows[i].getBoundingClientRect();
                if (rect.top <= line) active = i;
            }
            highlightChip(active);
        } catch (error) { report(error); }
    }

    /* ---------- inicialização ---------- */
    function start() {
        settingsLoad();
        refreshStatus(function (status) { fillSupport(status); });
        var attempts = 0;
        function attempt() {
            attempts++;
            var built = false;
            try { built = build(); } catch (error) { report(error); }
            if (built) {
                window.__wasUiReady = true;
                window.wasUi = { version: '1.0.0', view: function () { return STATE.view; }, state: STATE };
                window.wasUiRefresh = function () {
                    refreshStatus(function (status) { fillSupport(status); fillSettings(status); });
                    return true;
                };
                return;
            }
            if (attempts < 60) setTimeout(attempt, 350);
        }
        attempt();
        on(document, 'keydown', function (event) {
            var key = event.keyCode || event.which;
            if (key === 27) closeModal();
        });
        on(window, 'scroll', spy);
        on(window, 'resize', spy);
    }

    if (document.readyState === 'complete' || document.readyState === 'interactive') setTimeout(start, 0);
    else on(document, 'DOMContentLoaded', start);
})();
