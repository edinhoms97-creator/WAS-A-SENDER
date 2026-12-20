package com.wasasender.keygen;

import android.annotation.TargetApi;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.TranslateAnimation;
import android.widget.BaseAdapter;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int REQ_IMPORT_BATCH = 101;
    private static final int REQ_IMPORT_BACKUP = 102;
    private static final int REQ_EXPORT_JSON = 103;
    private static final int REQ_EXPORT_TXT = 104;

    private static final int TAB_GENERATE = 0;
    private static final int TAB_ONLINE = 1;
    private static final int TAB_HISTORY = 2;
    private static final int TAB_SETTINGS = 3;

    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US);

    private VaultStorage storage;
    private VaultModel vault = new VaultModel();
    private PinStore.PinRecord pinRecord;
    private AlertDialog onlineLicenseDialog;
    private AlertDialog adminTokenDialog;
    private EditText adminTokenInput;
    private String lastOnlineLicenseKey;
    private String lastOnlinePlanCode;

    private boolean unlocked = false;
    private boolean suppressNextAutoLock = false;
    private boolean verifyingPin = false;
    private int activeTab = TAB_GENERATE;
    private final StringBuilder pinBuffer = new StringBuilder();

    // Raiz com insets seguros para Android 6..16
    private FrameLayout rootFrame;

    // Tela PIN
    private LinearLayout lockView;
    private LinearLayout dotsRow;
    private TextView lockStatusTv;
    private final Runnable lockoutTick = new Runnable() {
        @Override
        public void run() {
            updateLockoutBanner();
        }
    };

    // Tela principal (quando desbloqueado)
    private LinearLayout appView;
    private LinearLayout tabBar;
    private final Button[] tabButtons = new Button[4];
    private FrameLayout contentFrame;

    // Import onboarding
    private ScrollView importView;
    private ScrollView onlineView;
    private TextView onlineLastStatusTv;
    private TextView onlineLastKeyTv;
    private LinearLayout onlineLastActions;
    private int pendingImportMode = VaultModel.MODE_REVERSE;
    private int pendingImportStart = 1001;

    // Aba Gerar
    private ScrollView generateView;
    private TextView statIssuedTv;
    private TextView statRemainTv;
    private TextView statTotalTv;
    private View progressFill;
    private TextView orderPillTv;
    private TextView nextPillTv;
    private TextView verifiedPillTv;
    private EditText noteInput;
    private Button generateBtn;
    private LinearLayout resultCard;
    private TextView resultMetaTv;
    private TextView resultNoteTv;
    private TextView resultKeyTv;
    private IssuedChartView issuedChartView;
    private final TextView[] chartRangeButtons = new TextView[4];
    private int chartRange = 0;

    // Aba Historico
    private LinearLayout historyView;
    private EditText historySearchEt;
    private TextView historyCountTv;
    private TextView historyEmptyTv;
    private ListView historyListView;
    private final List<VaultModel.IssuedEntry> filteredHistory = new ArrayList<VaultModel.IssuedEntry>();
    private HistoryAdapter historyAdapter;

    // Aba Ajustes
    private ScrollView settingsView;
    private TextView settingsBatchInfoTv;
    private TextView settingsOrderSummaryTv;
    private CheckBox secureCheck;
    private CheckBox waTplCheck;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        storage = new VaultStorage(this);
        pinRecord = storage.loadPin();
        try {
            vault = storage.loadVault();
        } catch (IOException e) {
            vault = new VaultModel();
        }
        applySecureFlag();

        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(UiKit.BG_CANVAS);
        rootFrame.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                if (Build.VERSION.SDK_INT >= 30) {
                    applyInsetsApi30(v, insets);
                } else {
                    v.setPadding(
                            insets.getSystemWindowInsetLeft(),
                            insets.getSystemWindowInsetTop(),
                            insets.getSystemWindowInsetRight(),
                            insets.getSystemWindowInsetBottom());
                }
                return insets;
            }
        });

        lockView = buildLockView();
        appView = buildAppView();
        rootFrame.addView(appView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        rootFrame.addView(lockView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(rootFrame);
        rootFrame.requestApplyInsets();
        showLocked();
    }

    @Override
    protected void onResume() {
        super.onResume();
        suppressNextAutoLock = false;
        if (!unlocked) {
            updateLockoutBanner();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        main.removeCallbacks(lockoutTick);
        if (unlocked && !suppressNextAutoLock && !isChangingConfigurations()) {
            showLocked();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacks(lockoutTick);
        dismissOnlineDialogsForLock();
        lastOnlineLicenseKey = null;
        lastOnlinePlanCode = null;
        bg.shutdownNow();
    }

    @Override
    public void onBackPressed() {
        if (unlocked && vault.hasKeys() && activeTab != TAB_GENERATE) {
            selectTab(TAB_GENERATE);
            return;
        }
        super.onBackPressed();
    }

    @TargetApi(30)
    private static void applyInsetsApi30(View v, WindowInsets insets) {
        Insets sys = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        Insets ime = insets.getInsets(WindowInsets.Type.ime());
        v.setPadding(sys.left, sys.top, sys.right, Math.max(sys.bottom, ime.bottom));
    }

    private void applySecureFlag() {
        if (vault.secureScreen) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    // =========================================================================
    // TELA DE BLOQUEIO (PIN)
    // =========================================================================

    private LinearLayout buildLockView() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(UiKit.BG_CANVAS);
        wrap.setGravity(Gravity.CENTER);
        int pad = UiKit.dp(this, 24);
        wrap.setPadding(pad, pad, pad, pad);

        LinearLayout card = UiKit.card(this, 22);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wrap.addView(card, clp);

        TextView badge = UiKit.badgeW(this, 52, 22f, 13f);
        card.addView(badge);

        TextView title = UiKit.label(this, "WAS A SENDER", 18f, UiKit.TEXT_PRIMARY, true);
        title.setGravity(Gravity.CENTER);
        card.addView(title, UiKit.matchWrapTop(this, 12));

        TextView sub = UiKit.label(this, "Gerador de Chaves  •  Offline", 12.5f, UiKit.TEXT_MUTED, false);
        sub.setGravity(Gravity.CENTER);
        card.addView(sub, UiKit.matchWrapTop(this, 2));

        TextView prompt = UiKit.label(this, "Digite o PIN de acesso", 13.5f, UiKit.TEXT_SECONDARY, true);
        prompt.setGravity(Gravity.CENTER);
        card.addView(prompt, UiKit.matchWrapTop(this, 20));

        dotsRow = new LinearLayout(this);
        dotsRow.setOrientation(LinearLayout.HORIZONTAL);
        dotsRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dlp = UiKit.matchWrapTop(this, 14);
        card.addView(dotsRow, dlp);

        lockStatusTv = UiKit.label(this, " ", 12f, UiKit.TEXT_MUTED, false);
        lockStatusTv.setGravity(Gravity.CENTER);
        card.addView(lockStatusTv, UiKit.matchWrapTop(this, 10));

        // Teclado numerico 3x4
        String[][] rows = new String[][] {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"C", "0", "⌫"}
        };
        LinearLayout padBox = new LinearLayout(this);
        padBox.setOrientation(LinearLayout.VERTICAL);
        card.addView(padBox, UiKit.matchWrapTop(this, 14));

        for (int r = 0; r < rows.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = UiKit.matchWrap();
            if (r > 0) rlp.topMargin = UiKit.dp(this, 10);
            padBox.addView(row, rlp);

            for (int c = 0; c < 3; c++) {
                final String key = rows[r][c];
                Button kb = new Button(this);
                kb.setText(key);
                kb.setAllCaps(false);
                kb.setStateListAnimator(null);
                boolean isDigit = key.length() == 1 && key.charAt(0) >= '0' && key.charAt(0) <= '9';
                kb.setTextSize(TypedValue.COMPLEX_UNIT_SP, isDigit ? 20f : 16f);
                kb.setTextColor(isDigit ? UiKit.TEXT_PRIMARY : UiKit.TEXT_SECONDARY);
                kb.setTypeface(isDigit ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                kb.setBackground(UiKit.rippleBox(this,
                        isDigit ? UiKit.BG_ELEVATED : UiKit.BG_SURFACE,
                        isDigit ? UiKit.BORDER_STRONG : UiKit.BORDER,
                        1, 12, false));
                kb.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0, UiKit.dp(this, 56), 1f);
                if (c > 0) klp.leftMargin = UiKit.dp(this, 10);
                kb.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        onPinKey(key);
                    }
                });
                row.addView(kb, klp);
            }
        }
        return wrap;
    }

    private void rebuildPinDots() {
        dotsRow.removeAllViews();
        int len = Math.max(PinStore.MIN_PIN_LENGTH, Math.min(PinStore.MAX_PIN_LENGTH, pinRecord.length));
        int sz = UiKit.dp(this, 14);
        int gap = UiKit.dp(this, 14);
        for (int i = 0; i < len; i++) {
            View dot = new View(this);
            boolean filled = i < pinBuffer.length();
            dot.setBackground(UiKit.box(this,
                    filled ? UiKit.ACCENT : UiKit.BG_INPUT,
                    filled ? UiKit.ACCENT : UiKit.BORDER_STRONG,
                    1.5f, 99f));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
            if (i > 0) lp.leftMargin = gap;
            dotsRow.addView(dot, lp);
        }
    }

    private void showLocked() {
        dismissOnlineDialogsForLock();
        unlocked = false;
        verifyingPin = false;
        pinBuffer.setLength(0);
        pinRecord = storage.loadPin();
        rebuildPinDots();
        lockStatusTv.setText(" ");
        lockStatusTv.setTextColor(UiKit.TEXT_MUTED);
        lockView.setVisibility(View.VISIBLE);
        appView.setVisibility(View.GONE);
        updateLockoutBanner();
    }

    private void updateLockoutBanner() {
        main.removeCallbacks(lockoutTick);
        long rem = storage.remainingLockoutMs();
        if (rem > 0) {
            long sec = (rem + 999L) / 1000L;
            lockStatusTv.setText("Muitas tentativas. Aguarde " + sec + "s.");
            lockStatusTv.setTextColor(UiKit.DANGER_TEXT);
            main.postDelayed(lockoutTick, 500L);
        } else if (!verifyingPin && lockStatusTv.getText().toString().startsWith("Muitas tentativas")) {
            lockStatusTv.setText(" ");
            lockStatusTv.setTextColor(UiKit.TEXT_MUTED);
        }
    }

    private void onPinKey(String key) {
        if (verifyingPin) return;
        if (storage.remainingLockoutMs() > 0) {
            shake(dotsRow);
            updateLockoutBanner();
            return;
        }
        if ("C".equals(key)) {
            pinBuffer.setLength(0);
            lockStatusTv.setText(" ");
            rebuildPinDots();
            return;
        }
        if ("⌫".equals(key)) {
            if (pinBuffer.length() > 0) {
                pinBuffer.deleteCharAt(pinBuffer.length() - 1);
                rebuildPinDots();
            }
            return;
        }
        int targetLen = pinRecord.length;
        if (pinBuffer.length() < targetLen) {
            pinBuffer.append(key);
            rebuildPinDots();
        }
        if (pinBuffer.length() == targetLen) {
            final String attempt = pinBuffer.toString();
            final PinStore.PinRecord rec = pinRecord;
            verifyingPin = true;
            lockStatusTv.setText("Verificando...");
            lockStatusTv.setTextColor(UiKit.TEXT_MUTED);
            bg.execute(new Runnable() {
                @Override
                public void run() {
                    final boolean ok = PinStore.verify(attempt, rec);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            verifyingPin = false;
                            pinBuffer.setLength(0);
                            if (ok) {
                                storage.clearFailures();
                                enterApp();
                            } else {
                                int fails = storage.recordFailure();
                                rebuildPinDots();
                                shake(dotsRow);
                                if (fails >= PinStore.MAX_FAILED_ATTEMPTS) {
                                    updateLockoutBanner();
                                } else {
                                    int left = PinStore.MAX_FAILED_ATTEMPTS - fails;
                                    lockStatusTv.setText("PIN incorreto (" + left + " tentativa" + (left == 1 ? "" : "s") + " restante" + (left == 1 ? "" : "s") + ").");
                                    lockStatusTv.setTextColor(UiKit.DANGER_TEXT);
                                }
                            }
                        }
                    });
                }
            });
        }
    }

    private void shake(View v) {
        TranslateAnimation anim = new TranslateAnimation(-16, 16, 0, 0);
        anim.setDuration(55);
        anim.setRepeatMode(TranslateAnimation.REVERSE);
        anim.setRepeatCount(4);
        v.startAnimation(anim);
    }

    private void enterApp() {
        unlocked = true;
        lockView.setVisibility(View.GONE);
        appView.setVisibility(View.VISIBLE);
        refreshShell();
    }

    // =========================================================================
    // ESTRUTURA PRINCIPAL
    // =========================================================================

    private LinearLayout buildAppView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiKit.BG_CANVAS);

        // Barra superior
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(UiKit.BG_SURFACE);
        header.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 12), UiKit.dp(this, 16), UiKit.dp(this, 12));
        root.addView(header, UiKit.matchWrap());

        header.addView(UiKit.badgeW(this, 36, 16f, 9f));
        header.addView(UiKit.spacer(this, 10, 1));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.addView(UiKit.label(this, "WAS Keygen", 15.5f, UiKit.TEXT_PRIMARY, true));
        titleCol.addView(UiKit.label(this, "WAS A SENDER  •  Online + offline", 11.5f, UiKit.TEXT_MUTED, false));
        header.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button lockBtn = UiKit.secondaryButton(this, "Bloquear", 36);
        lockBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        lockBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLocked();
            }
        });
        header.addView(lockBtn);

        root.addView(UiKit.divider(this, 0, 0));

        // Conteúdo da importação inicial e das quatro abas principais.
        contentFrame = new FrameLayout(this);
        root.addView(contentFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        importView = buildImportView();
        generateView = buildGenerateView();
        onlineView = buildOnlineView();
        historyView = buildHistoryView();
        settingsView = buildSettingsView();

        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        contentFrame.addView(importView, fp);
        contentFrame.addView(generateView, fp);
        contentFrame.addView(onlineView, fp);
        contentFrame.addView(historyView, fp);
        contentFrame.addView(settingsView, fp);

        // Navegação inferior com vetores locais; não depende de rede nem de fontes de ícones.
        tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setBackgroundColor(UiKit.BG_SURFACE);
        tabBar.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 5), UiKit.dp(this, 8), UiKit.dp(this, 5));
        int[] tabIcons = new int[] {
                R.drawable.ic_nav_home,
                R.drawable.ic_nav_online,
                R.drawable.ic_nav_history,
                R.drawable.ic_nav_settings
        };
        String[] tabLabels = new String[] {"Início", "Online", "Histórico", "Ajustes"};
        for (int i = 0; i < tabButtons.length; i++) {
            final int idx = i;
            Button tb = new Button(this);
            tb.setText(tabLabels[i]);
            tb.setAllCaps(false);
            tb.setMaxLines(1);
            tb.setMinWidth(0);
            tb.setMinimumWidth(0);
            tb.setStateListAnimator(null);
            tb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            tb.setTypeface(Typeface.DEFAULT_BOLD);
            tb.setGravity(Gravity.CENTER);
            tb.setPadding(0, UiKit.dp(this, 2), 0, UiKit.dp(this, 2));
            tb.setCompoundDrawablePadding(UiKit.dp(this, 2));
            Drawable icon = getDrawable(tabIcons[i]).mutate();
            icon.setColorFilter(UiKit.TEXT_SECONDARY, PorterDuff.Mode.SRC_IN);
            tb.setCompoundDrawablesWithIntrinsicBounds(null, icon, null, null);
            tb.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectTab(idx); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, UiKit.dp(this, 52), 1f);
            if (i > 0) lp.leftMargin = UiKit.dp(this, 4);
            tabButtons[i] = tb;
            tabBar.addView(tb, lp);
        }
        root.addView(UiKit.divider(this, 0, 0));
        root.addView(tabBar, UiKit.matchWrap());

        return root;
    }

    private void refreshShell() {
        applySecureFlag();
        if (!vault.hasKeys()) {
            tabBar.setVisibility(View.GONE);
            importView.setVisibility(View.VISIBLE);
            generateView.setVisibility(View.GONE);
            onlineView.setVisibility(View.GONE);
            historyView.setVisibility(View.GONE);
            settingsView.setVisibility(View.GONE);
            return;
        }
        tabBar.setVisibility(View.VISIBLE);
        importView.setVisibility(View.GONE);
        selectTab(activeTab);
    }

    private void selectTab(int tab) {
        activeTab = tab;
        for (int i = 0; i < tabButtons.length; i++) {
            boolean sel = (i == tab);
            Button button = tabButtons[i];
            button.setTextColor(sel ? UiKit.ON_ACCENT : UiKit.TEXT_SECONDARY);
            button.setBackground(UiKit.rippleBox(this,
                    sel ? UiKit.ACCENT : UiKit.BG_SURFACE,
                    sel ? UiKit.ACCENT : UiKit.BORDER,
                    1, 14, sel));
            Drawable icon = button.getCompoundDrawables()[1];
            if (icon != null) {
                icon.mutate().setColorFilter(sel ? UiKit.ON_ACCENT : UiKit.TEXT_SECONDARY, PorterDuff.Mode.SRC_IN);
            }
        }
        generateView.setVisibility(tab == TAB_GENERATE ? View.VISIBLE : View.GONE);
        onlineView.setVisibility(tab == TAB_ONLINE ? View.VISIBLE : View.GONE);
        historyView.setVisibility(tab == TAB_HISTORY ? View.VISIBLE : View.GONE);
        settingsView.setVisibility(tab == TAB_SETTINGS ? View.VISIBLE : View.GONE);

        if (tab == TAB_GENERATE) refreshGenerate();
        else if (tab == TAB_ONLINE) refreshOnlineSummary();
        else if (tab == TAB_HISTORY) refreshHistory();
        else refreshSettings();
    }

    // =========================================================================
    // TELA DE IMPORTACAO INICIAL (QUANDO NAO HA CHAVES)
    // =========================================================================

    private ScrollView buildImportView() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = UiKit.dp(this, 16);
        body.setPadding(p, p, p, p);
        sv.addView(body, UiKit.matchWrap());

        body.addView(buildOnlineIssueCard(), UiKit.matchWrap());

        LinearLayout card = UiKit.card(this, 18);
        body.addView(card, UiKit.matchWrapTop(this, 14));

        card.addView(UiKit.label(this, "Importar lote de chaves offline", 17f, UiKit.TEXT_PRIMARY, true));
        TextView desc = UiKit.label(this,
                "Este APK não contém chaves embutidas. A emissão WAS1 offline funciona sem internet; a emissão online exige conexão HTTPS com o Supabase.\n\n"
                        + "Para emitir offline, selecione seu arquivo privado Keygen.exe (ou WAS-A-SENDER-MENSAGENS.zip ou um .txt com as 2.000 chaves) uma única vez. "
                        + "As chaves ficam salvas de forma privada e criptografada apenas neste aparelho.",
                13f, UiKit.TEXT_SECONDARY, false);
        desc.setLineSpacing(UiKit.dp(this, 3), 1f);
        card.addView(desc, UiKit.matchWrapTop(this, 10));

        card.addView(UiKit.divider(this, 16, 14));
        card.addView(UiKit.label(this, "Ordem inicial de emissão", 13.5f, UiKit.TEXT_PRIMARY, true));
        card.addView(UiKit.label(this,
                "Como o Keygen do PC começa na chave #1, começar na #2000 para trás evita entregar a mesma chave duas vezes.",
                12f, UiKit.TEXT_MUTED, false), UiKit.matchWrapTop(this, 3));

        final RadioGroup rg = new RadioGroup(this);
        rg.setOrientation(RadioGroup.VERTICAL);
        final RadioButton rbRev = makeRadio("Do #2000 para baixo (recomendado com PC)");
        final RadioButton rbFwd = makeRadio("Do #1 para cima (mesma ordem do PC)");
        final RadioButton rbCustom = makeRadio("A partir de um número específico");
        rg.addView(rbRev);
        rg.addView(rbFwd);
        rg.addView(rbCustom);
        rbRev.setChecked(true);
        card.addView(rg, UiKit.matchWrapTop(this, 8));

        final LinearLayout customRow = new LinearLayout(this);
        customRow.setOrientation(LinearLayout.HORIZONTAL);
        customRow.setGravity(Gravity.CENTER_VERTICAL);
        customRow.setVisibility(View.GONE);
        final EditText startEt = UiKit.input(this, "Ex.: 1001");
        startEt.setInputType(InputType.TYPE_CLASS_NUMBER);
        startEt.setText("1001");
        startEt.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        final Button dirBtn = UiKit.secondaryButton(this, "Subindo ↑", 42);
        dirBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pendingImportMode == VaultModel.MODE_CUSTOM_DOWN) {
                    pendingImportMode = VaultModel.MODE_CUSTOM_UP;
                    dirBtn.setText("Subindo ↑");
                } else {
                    pendingImportMode = VaultModel.MODE_CUSTOM_DOWN;
                    dirBtn.setText("Descendo ↓");
                }
            }
        });
        customRow.addView(startEt, UiKit.weightWrap(1f));
        customRow.addView(UiKit.spacer(this, 8, 1));
        customRow.addView(dirBtn);
        card.addView(customRow, UiKit.matchWrapTop(this, 8));

        rg.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                if (checkedId == rbRev.getId()) {
                    pendingImportMode = VaultModel.MODE_REVERSE;
                    customRow.setVisibility(View.GONE);
                } else if (checkedId == rbFwd.getId()) {
                    pendingImportMode = VaultModel.MODE_FORWARD;
                    customRow.setVisibility(View.GONE);
                } else {
                    pendingImportMode = VaultModel.MODE_CUSTOM_UP;
                    dirBtn.setText("Subindo ↑");
                    customRow.setVisibility(View.VISIBLE);
                }
            }
        });

        Button importBtn = UiKit.primaryButton(this, "Selecionar Keygen.exe / .txt / .zip", 50);
        importBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (rbCustom.isChecked()) {
                    int n = parseIntSafe(startEt.getText().toString(), 1001);
                    pendingImportStart = Math.max(1, Math.min(KeyParser.EXPECTED_COUNT, n));
                }
                openBatchPicker();
            }
        });
        card.addView(importBtn, UiKit.matchWrapTop(this, 18));

        Button pinBtn = UiKit.secondaryButton(this, "Alterar PIN de acesso", 42);
        pinBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChangePinDialog();
            }
        });
        card.addView(pinBtn, UiKit.matchWrapTop(this, 10));

        return sv;
    }

    private LinearLayout buildOnlineIssueCard() {
        LinearLayout card = UiKit.card(this, 16);
        card.addView(UiKit.label(this, "Licenças online", 15f, UiKit.TEXT_PRIMARY, true));
        card.addView(UiKit.label(this,
                "Teste, 1m, 3m, 6m ou 12m. A validade começa na primeira ativação e a licença é registrada no Supabase.",
                12f, UiKit.TEXT_MUTED, false), UiKit.matchWrapTop(this, 4));
        Button issueOnline = UiKit.primaryButton(this, "Escolher plano e emitir online", 46);
        issueOnline.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showOnlineLicenseDialog(); }
        });
        card.addView(issueOnline, UiKit.matchWrapTop(this, 10));
        card.addView(UiKit.label(this,
                "O token administrativo é solicitado a cada emissão e não é persistido no aparelho.",
                11.5f, UiKit.TEXT_MUTED, false), UiKit.matchWrapTop(this, 6));
        return card;
    }

    private ScrollView buildOnlineView() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int padding = UiKit.dp(this, 16);
        body.setPadding(padding, padding, padding, padding);
        scroll.addView(body, UiKit.matchWrap());

        body.addView(UiKit.label(this, "Licenças Online", 20f, UiKit.TEXT_PRIMARY, true));
        body.addView(UiKit.label(this,
                "Emissão segura via Supabase HTTPS. O token administrativo é solicitado a cada emissão e apagado após o envio.",
                12f, UiKit.TEXT_MUTED, false), UiKit.matchWrapTop(this, 4));

        LinearLayout plansCard = UiKit.card(this, 14);
        body.addView(plansCard, UiKit.matchWrapTop(this, 14));
        plansCard.addView(UiKit.label(this, "Selecione um plano", 14f, UiKit.TEXT_PRIMARY, true));
        final String[] badges = {"7D", "1M", "3M", "6M", "12M"};
        final String[] details = {
                "7 dias a partir da primeira ativação",
                "1 mês de calendário",
                "3 meses de calendário",
                "6 meses de calendário",
                "12 meses de calendário"
        };
        for (int i = 0; i < OnlineLicensePlans.count(); i++) {
            final int planIndex = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(UiKit.dp(this, 9), UiKit.dp(this, 7), UiKit.dp(this, 8), UiKit.dp(this, 7));
            row.setBackground(UiKit.rippleBox(this, UiKit.BG_INPUT, UiKit.BORDER, 1, 12, false));

            TextView badge = UiKit.label(this, badges[i], 10.5f, UiKit.ACCENT, true);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(UiKit.box(this, UiKit.ACCENT_DEEP, UiKit.BORDER_STRONG, 1, 8));
            row.addView(badge, new LinearLayout.LayoutParams(UiKit.dp(this, 38), UiKit.dp(this, 32)));

            LinearLayout description = new LinearLayout(this);
            description.setOrientation(LinearLayout.VERTICAL);
            description.setPadding(UiKit.dp(this, 9), 0, UiKit.dp(this, 5), 0);
            TextView planTitle = UiKit.label(this, "Plano " + OnlineLicensePlans.labelAt(i), 12.5f,
                    UiKit.TEXT_PRIMARY, true);
            TextView planDetail = UiKit.label(this, details[i], 10.5f, UiKit.TEXT_MUTED, false);
            description.addView(planTitle);
            description.addView(planDetail, UiKit.matchWrapTop(this, 2));
            row.addView(description, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Button issue = UiKit.secondaryButton(this, "Emitir", 36);
            issue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            issue.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showOnlineLicenseDialog(planIndex); }
            });
            row.addView(issue);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showOnlineLicenseDialog(planIndex); }
            });
            plansCard.addView(row, UiKit.matchWrapTop(this, i == 0 ? 10 : 7));
        }

        LinearLayout lastCard = UiKit.card(this, 14);
        body.addView(lastCard, UiKit.matchWrapTop(this, 14));
        lastCard.addView(UiKit.label(this, "Última licença online", 13.5f, UiKit.TEXT_PRIMARY, true));
        onlineLastStatusTv = UiKit.label(this, "", 11.5f, UiKit.TEXT_MUTED, false);
        lastCard.addView(onlineLastStatusTv, UiKit.matchWrapTop(this, 4));
        onlineLastKeyTv = new TextView(this);
        onlineLastKeyTv.setTextColor(UiKit.TEXT_PRIMARY);
        onlineLastKeyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        onlineLastKeyTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        onlineLastKeyTv.setTextIsSelectable(true);
        onlineLastKeyTv.setBackground(UiKit.box(this, UiKit.BG_INPUT, UiKit.BORDER_STRONG, 1, 10));
        onlineLastKeyTv.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 11), UiKit.dp(this, 10), UiKit.dp(this, 11));
        lastCard.addView(onlineLastKeyTv, UiKit.matchWrapTop(this, 9));

        onlineLastActions = new LinearLayout(this);
        onlineLastActions.setOrientation(LinearLayout.HORIZONTAL);
        Button copyOnline = UiKit.secondaryButton(this, "Copiar", 40);
        copyOnline.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (onlineLastKeyTv != null) copyKey(onlineLastKeyTv.getText().toString());
            }
        });
        Button shareOnline = UiKit.primaryButton(this, "WhatsApp", 40);
        shareOnline.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (lastOnlineLicenseKey != null && OnlineLicensePlans.isSupported(lastOnlinePlanCode)) {
                    shareOnlineLicense(lastOnlineLicenseKey, OnlineLicensePlans.labelForCode(lastOnlinePlanCode));
                }
            }
        });
        onlineLastActions.addView(copyOnline, UiKit.weightWrap(1f));
        onlineLastActions.addView(UiKit.spacer(this, 8, 1));
        onlineLastActions.addView(shareOnline, UiKit.weightWrap(1f));
        lastCard.addView(onlineLastActions, UiKit.matchWrapTop(this, 8));
        refreshOnlineSummary();
        return scroll;
    }

    private void refreshOnlineSummary() {
        if (onlineLastStatusTv == null || onlineLastKeyTv == null || onlineLastActions == null) return;
        if (lastOnlineLicenseKey == null || !OnlineLicensePlans.isSupported(lastOnlinePlanCode)) {
            onlineLastStatusTv.setText("Nenhuma licença emitida nesta sessão.");
            onlineLastKeyTv.setVisibility(View.GONE);
            onlineLastActions.setVisibility(View.GONE);
            return;
        }
        onlineLastStatusTv.setText("Plano " + OnlineLicensePlans.labelForCode(lastOnlinePlanCode)
                + " • validade a partir da primeira ativação");
        onlineLastKeyTv.setText(lastOnlineLicenseKey);
        onlineLastKeyTv.setVisibility(View.VISIBLE);
        onlineLastActions.setVisibility(View.VISIBLE);
    }

    private void dismissOnlineDialogsForLock() {
        if (adminTokenInput != null) adminTokenInput.setText("");
        AlertDialog tokenDialog = adminTokenDialog;
        adminTokenInput = null;
        adminTokenDialog = null;
        if (tokenDialog != null && tokenDialog.isShowing()) tokenDialog.dismiss();

        AlertDialog issueDialog = onlineLicenseDialog;
        onlineLicenseDialog = null;
        if (issueDialog != null && issueDialog.isShowing()) issueDialog.dismiss();
    }

    private void renderLastOnlineLicense(TextView status, TextView keyOutput, LinearLayout actions) {
        if (lastOnlineLicenseKey == null || !OnlineLicensePlans.isSupported(lastOnlinePlanCode)) return;
        String label = OnlineLicensePlans.labelForCode(lastOnlinePlanCode);
        status.setText("Última licença online emitida: " + label + ". A validade começa na primeira ativação.");
        status.setTextColor(UiKit.TEXT_PRIMARY);
        keyOutput.setText(lastOnlineLicenseKey);
        keyOutput.setTag(lastOnlinePlanCode);
        keyOutput.setVisibility(View.VISIBLE);
        actions.setVisibility(View.VISIBLE);
    }

    private void showOnlineLicenseDialog() {
        showOnlineLicenseDialog(0);
    }

    private void showOnlineLicenseDialog(int initialPlanIndex) {
        final String configProblem = OnlineLicenseClient.configurationProblem(
                LicenseApiConfig.SUPABASE_URL, LicenseApiConfig.PUBLIC_API_KEY);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = UiKit.dp(this, 18);
        content.setPadding(pad, pad, pad, pad);
        scroll.addView(content, UiKit.matchWrap());

        content.addView(UiKit.label(this, "Plano online", 13.5f, UiKit.TEXT_SECONDARY, true));
        final Spinner planSpinner = new Spinner(this);
        ArrayAdapter<String> planAdapter = new ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_item, OnlineLicensePlans.labels());
        planAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        planSpinner.setAdapter(planAdapter);
        planSpinner.setSelection(Math.max(0, Math.min(OnlineLicensePlans.count() - 1, initialPlanIndex)));
        planSpinner.setBackground(UiKit.box(this, UiKit.BG_INPUT, UiKit.BORDER_STRONG, 1, 10));
        planSpinner.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 4), UiKit.dp(this, 10), UiKit.dp(this, 4));
        content.addView(planSpinner, UiKit.matchWrapTop(this, 6));

        content.addView(UiKit.label(this,
                "Teste = 7 dias. Os planos 1m, 3m, 6m e 12m usam meses de calendário. A validade começa na primeira ativação online.",
                12f, UiKit.TEXT_MUTED, false), UiKit.matchWrapTop(this, 8));

        final TextView status = UiKit.label(this,
                configProblem == null
                        ? "O token administrativo será pedido para esta emissão e não será persistido."
                        : configProblem,
                12f, configProblem == null ? UiKit.TEXT_MUTED : UiKit.DANGER_TEXT, false);
        status.setLineSpacing(UiKit.dp(this, 2), 1f);
        content.addView(status, UiKit.matchWrapTop(this, 10));

        final TextView keyOutput = new TextView(this);
        keyOutput.setTextColor(UiKit.TEXT_PRIMARY);
        keyOutput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        keyOutput.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        keyOutput.setBackground(UiKit.box(this, UiKit.BG_INPUT, UiKit.BORDER_STRONG, 1, 10));
        keyOutput.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 13), UiKit.dp(this, 10), UiKit.dp(this, 13));
        keyOutput.setGravity(Gravity.CENTER);
        keyOutput.setTextIsSelectable(true);
        keyOutput.setVisibility(View.GONE);
        keyOutput.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String key = keyOutput.getText().toString();
                if (!key.isEmpty()) copyKey(key);
            }
        });
        content.addView(keyOutput, UiKit.matchWrapTop(this, 12));

        final LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setVisibility(View.GONE);
        Button copy = UiKit.secondaryButton(this, "Copiar", 44);
        copy.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String key = keyOutput.getText().toString();
                if (!key.isEmpty()) copyKey(key);
            }
        });
        final Button share = UiKit.primaryButton(this, "WhatsApp", 44);
        share.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String key = keyOutput.getText().toString();
                Object code = keyOutput.getTag();
                if (!key.isEmpty() && code instanceof String && OnlineLicensePlans.isSupported((String) code)) {
                    shareOnlineLicense(key, OnlineLicensePlans.labelForCode((String) code));
                }
            }
        });
        actions.addView(copy, UiKit.weightWrap(1f));
        actions.addView(UiKit.spacer(this, 8, 1));
        actions.addView(share, UiKit.weightWrap(1f));
        content.addView(actions, UiKit.matchWrapTop(this, 8));

        final Button issueButton = UiKit.primaryButton(this, "Emitir licença online", 48);
        issueButton.setEnabled(configProblem == null);
        issueButton.setAlpha(configProblem == null ? 1f : 0.5f);
        content.addView(issueButton, UiKit.matchWrapTop(this, 14));

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Nova licença online")
                .setView(scroll)
                .setNegativeButton("Fechar", null)
                .create();
        onlineLicenseDialog = dialog;
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface ignored) {
                if (onlineLicenseDialog == dialog) onlineLicenseDialog = null;
            }
        });
        renderLastOnlineLicense(status, keyOutput, actions);
        issueButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int index = planSpinner.getSelectedItemPosition();
                final String planCode;
                try {
                    planCode = OnlineLicensePlans.codeAt(index);
                } catch (IllegalArgumentException e) {
                    status.setText("Selecione um plano online válido.");
                    return;
                }
                promptAdminToken(planCode, issueButton, status, keyOutput, actions, dialog);
            }
        });
        dialog.show();
    }

    private void promptAdminToken(final String planCode, final Button issueButton,
            final TextView status, final TextView keyOutput,
            final LinearLayout actions, final AlertDialog onlineDialog) {
        final EditText tokenInput = UiKit.input(this, "Token administrativo do Supabase");
        tokenInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        tokenInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(256)});
        tokenInput.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) tokenInput.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);

        final AlertDialog tokenDialog = new AlertDialog.Builder(this)
                .setTitle("Autorizar emissão online")
                .setMessage("Digite o token administrativo. Ele será enviado somente ao Supabase por HTTPS e não será persistido em arquivo ou preferências.")
                .setView(tokenInput)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Emitir", null)
                .create();
        adminTokenDialog = tokenDialog;
        adminTokenInput = tokenInput;
        tokenDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface ignored) {
                tokenInput.setText("");
                if (adminTokenInput == tokenInput) adminTokenInput = null;
                if (adminTokenDialog == tokenDialog) adminTokenDialog = null;
            }
        });
        tokenDialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface ignored) {
                tokenDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        char[] adminToken = tokenInput.getText().toString().trim().toCharArray();
                        if (adminToken.length < 32) {
                            Arrays.fill(adminToken, '\0');
                            tokenInput.setError("O token precisa ter pelo menos 32 caracteres.");
                            return;
                        }
                        tokenInput.setText("");
                        tokenDialog.dismiss();
                        startOnlineIssue(planCode, adminToken, issueButton,
                                status, keyOutput, actions, onlineDialog);
                    }
                });
            }
        });
        tokenDialog.show();
    }

    private void startOnlineIssue(final String planCode, final char[] adminToken,
            final Button issueButton, final TextView status,
            final TextView keyOutput, final LinearLayout actions, final AlertDialog onlineDialog) {
        status.setText("Conectando ao Supabase e registrando a licença…");
        status.setTextColor(UiKit.TEXT_MUTED);
        keyOutput.setText("");
        keyOutput.setTag(null);
        keyOutput.setVisibility(View.GONE);
        actions.setVisibility(View.GONE);
        issueButton.setEnabled(false);
        issueButton.setText("Emitindo…");
        onlineDialog.setCancelable(false);
        onlineDialog.setCanceledOnTouchOutside(false);
        final Button closeButton = onlineDialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        if (closeButton != null) closeButton.setEnabled(false);

        try {
            bg.execute(new Runnable() {
                @Override public void run() {
                    OnlineLicenseClient.IssuedLicense issued = null;
                    String failure = null;
                    try {
                        issued = OnlineLicenseClient.issue(LicenseApiConfig.SUPABASE_URL,
                                LicenseApiConfig.PUBLIC_API_KEY, adminToken, planCode);
                    } catch (OnlineLicenseClient.LicenseException e) {
                        failure = e.getMessage();
                    } catch (RuntimeException e) {
                        failure = "Falha ao emitir a licença online. Tente novamente.";
                    } finally {
                        Arrays.fill(adminToken, '\0');
                    }
                    final OnlineLicenseClient.IssuedLicense result = issued;
                    final String error = failure;
                    main.post(new Runnable() {
                        @Override public void run() {
                            if (result != null) {
                                lastOnlineLicenseKey = result.key;
                                lastOnlinePlanCode = result.planCode;
                                refreshOnlineSummary();
                            }
                            if (isFinishing() || !onlineDialog.isShowing()) return;
                            issueButton.setEnabled(true);
                            issueButton.setText("Emitir licença online");
                            onlineDialog.setCancelable(true);
                            onlineDialog.setCanceledOnTouchOutside(true);
                            if (closeButton != null) closeButton.setEnabled(true);
                            if (result == null) {
                                status.setText(error == null
                                        ? "Falha ao emitir a licença online. Tente novamente." : error);
                                status.setTextColor(UiKit.DANGER_TEXT);
                                return;
                            }
                            String label = OnlineLicensePlans.labelForCode(result.planCode);
                            status.setText("Licença " + label + " emitida e registrada no Supabase. "
                                    + "A validade começa na primeira ativação online.");
                            status.setTextColor(UiKit.TEXT_PRIMARY);
                            keyOutput.setText(result.key);
                            keyOutput.setTag(result.planCode);
                            keyOutput.setVisibility(View.VISIBLE);
                            actions.setVisibility(View.VISIBLE);
                        }
                    });
                }
            });
        } catch (RuntimeException e) {
            Arrays.fill(adminToken, '\0');
            issueButton.setEnabled(true);
            issueButton.setText("Emitir licença online");
            onlineDialog.setCancelable(true);
            onlineDialog.setCanceledOnTouchOutside(true);
            if (closeButton != null) closeButton.setEnabled(true);
            status.setText("Falha ao iniciar a emissão. Tente novamente.");
            status.setTextColor(UiKit.DANGER_TEXT);
        }
    }

    private RadioButton makeRadio(String text) {
        RadioButton rb = new RadioButton(this);
        rb.setText(text);
        rb.setTextColor(UiKit.TEXT_PRIMARY);
        rb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        rb.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 6), 0, UiKit.dp(this, 6));
        return rb;
    }

    // =========================================================================
    // ABA GERAR
    // =========================================================================

    private ScrollView buildGenerateView() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = UiKit.dp(this, 16);
        body.setPadding(p, p, p, p);
        sv.addView(body, UiKit.matchWrap());

        // Card de estatisticas
        LinearLayout statsCard = UiKit.card(this, 16);
        body.addView(statsCard, UiKit.matchWrap());

        LinearLayout kpiRow = new LinearLayout(this);
        kpiRow.setOrientation(LinearLayout.HORIZONTAL);
        statsCard.addView(kpiRow, UiKit.matchWrap());

        statIssuedTv = addKpi(kpiRow, "Emitidas");
        kpiRow.addView(UiKit.spacer(this, 8, 1));
        statRemainTv = addKpi(kpiRow, "Restantes");
        kpiRow.addView(UiKit.spacer(this, 8, 1));
        statTotalTv = addKpi(kpiRow, "Total");

        FrameLayout progressTrack = new FrameLayout(this);
        progressTrack.setBackground(UiKit.box(this, UiKit.BG_ELEVATED, UiKit.BORDER, 1, 99));
        LinearLayout.LayoutParams ptlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 7));
        ptlp.topMargin = UiKit.dp(this, 12);
        statsCard.addView(progressTrack, ptlp);

        progressFill = new View(this);
        progressFill.setBackground(UiKit.box(this, UiKit.ACCENT, 0, 0, 99));
        progressTrack.addView(progressFill, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout pillRow = new LinearLayout(this);
        pillRow.setOrientation(LinearLayout.HORIZONTAL);
        statsCard.addView(pillRow, UiKit.matchWrapTop(this, 12));

        orderPillTv = UiKit.pill(this, "Ordem: #2000 ↓", UiKit.BG_ELEVATED, UiKit.BORDER_STRONG, UiKit.TEXT_SECONDARY);
        nextPillTv = UiKit.pill(this, "Próxima: #2000", UiKit.BG_ELEVATED, UiKit.BORDER_STRONG, UiKit.TEXT_PRIMARY);
        pillRow.addView(orderPillTv);
        pillRow.addView(UiKit.spacer(this, 8, 1));
        pillRow.addView(nextPillTv);

        verifiedPillTv = UiKit.pill(this, "Lote oficial verificado", UiKit.ACCENT_DEEP, UiKit.BORDER_STRONG, UiKit.ACCENT);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = UiKit.dp(this, 8);
        statsCard.addView(verifiedPillTv, vlp);

        LinearLayout chartCard = UiKit.card(this, 14);
        body.addView(chartCard, UiKit.matchWrapTop(this, 12));
        LinearLayout chartTitleRow = new LinearLayout(this);
        chartTitleRow.setOrientation(LinearLayout.HORIZONTAL);
        chartTitleRow.setGravity(Gravity.CENTER_VERTICAL);
        chartTitleRow.addView(UiKit.label(this, "Atividade de emissão", 13.5f, UiKit.TEXT_PRIMARY, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        chartTitleRow.addView(UiKit.label(this, "WAS1", 10.5f, UiKit.ACCENT, true));
        chartCard.addView(chartTitleRow, UiKit.matchWrap());

        LinearLayout chartRanges = new LinearLayout(this);
        chartRanges.setOrientation(LinearLayout.HORIZONTAL);
        String[] rangeLabels = {"7D", "1M", "6M", "1A"};
        for (int i = 0; i < rangeLabels.length; i++) {
            final int rangeIndex = i;
            TextView rangeButton = UiKit.label(this, rangeLabels[i], 10f, UiKit.TEXT_MUTED, true);
            rangeButton.setGravity(Gravity.CENTER);
            rangeButton.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 5), UiKit.dp(this, 8), UiKit.dp(this, 5));
            rangeButton.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { setChartRange(rangeIndex); }
            });
            chartRangeButtons[i] = rangeButton;
            LinearLayout.LayoutParams rangeLp = new LinearLayout.LayoutParams(0,
                    UiKit.dp(this, 30), 1f);
            if (i > 0) rangeLp.leftMargin = UiKit.dp(this, 5);
            chartRanges.addView(rangeButton, rangeLp);
        }
        chartCard.addView(chartRanges, UiKit.matchWrapTop(this, 7));

        issuedChartView = new IssuedChartView(this);
        chartCard.addView(issuedChartView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 108)));
        setChartRange(chartRange);

        // Emissão online fica na aba própria; esta tela mantém o fluxo offline WAS1.

        // Card de emissao offline
        LinearLayout issueCard = UiKit.card(this, 16);
        body.addView(issueCard, UiKit.matchWrapTop(this, 14));

        issueCard.addView(UiKit.label(this, "Cliente / observação (opcional)", 13f, UiKit.TEXT_SECONDARY, true));
        noteInput = UiKit.input(this, "Ex.: João Silva - Pix");
        noteInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        issueCard.addView(noteInput, UiKit.matchWrapTop(this, 8));

        generateBtn = UiKit.primaryButton(this, "Gerar próxima chave", 52);
        generateBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onGenerateClick();
            }
        });
        issueCard.addView(generateBtn, UiKit.matchWrapTop(this, 12));

        // Card da ultima chave gerada
        resultCard = UiKit.card(this, 16);
        resultCard.setVisibility(View.GONE);
        body.addView(resultCard, UiKit.matchWrapTop(this, 14));

        resultMetaTv = UiKit.label(this, "", 12f, UiKit.TEXT_MUTED, true);
        resultCard.addView(resultMetaTv);

        resultNoteTv = UiKit.label(this, "", 13f, UiKit.TEXT_SECONDARY, false);
        resultCard.addView(resultNoteTv, UiKit.matchWrapTop(this, 2));

        resultKeyTv = new TextView(this);
        resultKeyTv.setTextColor(UiKit.TEXT_PRIMARY);
        resultKeyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        resultKeyTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        resultKeyTv.setBackground(UiKit.box(this, UiKit.BG_INPUT, UiKit.BORDER_STRONG, 1, 10));
        resultKeyTv.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 14), UiKit.dp(this, 12), UiKit.dp(this, 14));
        resultKeyTv.setGravity(Gravity.CENTER);
        resultKeyTv.setTextIsSelectable(true);
        resultKeyTv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String k = resultKeyTv.getText().toString();
                if (!k.isEmpty()) copyKey(k);
            }
        });
        resultCard.addView(resultKeyTv, UiKit.matchWrapTop(this, 10));

        LinearLayout actRow = new LinearLayout(this);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        resultCard.addView(actRow, UiKit.matchWrapTop(this, 12));

        Button copyBtn = UiKit.secondaryButton(this, "Copiar chave", 44);
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String k = resultKeyTv.getText().toString();
                if (!k.isEmpty()) copyKey(k);
            }
        });
        Button waBtn = UiKit.primaryButton(this, "WhatsApp", 44);
        waBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String k = resultKeyTv.getText().toString();
                if (!k.isEmpty()) shareWhatsApp(k);
            }
        });
        actRow.addView(copyBtn, UiKit.weightWrap(1f));
        actRow.addView(UiKit.spacer(this, 10, 1));
        actRow.addView(waBtn, UiKit.weightWrap(1f));

        return sv;
    }

    private TextView addKpi(LinearLayout row, String title) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackground(UiKit.box(this, UiKit.BG_ELEVATED, UiKit.BORDER, 1, 10));
        box.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 10), UiKit.dp(this, 8), UiKit.dp(this, 10));
        TextView val = UiKit.label(this, "0", 19f, UiKit.TEXT_PRIMARY, true);
        val.setGravity(Gravity.CENTER);
        TextView lbl = UiKit.label(this, title, 11.5f, UiKit.TEXT_MUTED, false);
        lbl.setGravity(Gravity.CENTER);
        box.addView(val);
        box.addView(lbl);
        row.addView(box, UiKit.weightWrap(1f));
        return val;
    }

    private void setChartRange(int range) {
        chartRange = Math.max(0, Math.min(3, range));
        for (int i = 0; i < chartRangeButtons.length; i++) {
            boolean selected = i == chartRange;
            TextView button = chartRangeButtons[i];
            if (button == null) continue;
            button.setTextColor(selected ? UiKit.ACCENT : UiKit.TEXT_MUTED);
            button.setBackground(UiKit.box(this,
                    selected ? UiKit.ACCENT_DEEP : UiKit.BG_ELEVATED,
                    selected ? UiKit.BORDER_STRONG : UiKit.BORDER, 1, 99));
        }
        if (issuedChartView != null) issuedChartView.setValues(buildChartValues(chartRange));
    }

    private int[] buildChartValues(int range) {
        final long dayMs = 24L * 60L * 60L * 1000L;
        long[] windows = {7L * dayMs, 30L * dayMs, 182L * dayMs, 365L * dayMs};
        long window = windows[Math.max(0, Math.min(windows.length - 1, range))];
        long bucket = Math.max(1L, window / 7L);
        long now = System.currentTimeMillis();
        int[] values = new int[7];
        for (VaultModel.IssuedEntry entry : vault.getHistorySorted("")) {
            if (entry.issuedAtMs <= 0L || entry.issuedAtMs > now) continue;
            long age = now - entry.issuedAtMs;
            if (age < window) {
                int index = 6 - (int) (age / bucket);
                if (index >= 0 && index < values.length) values[index]++;
            }
        }
        return values;
    }

    private final class IssuedChartView extends View {
        private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint areaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int[] values = new int[7];

        IssuedChartView(Context context) {
            super(context);
            gridPaint.setColor(UiKit.BORDER);
            gridPaint.setStyle(Paint.Style.STROKE);
            gridPaint.setStrokeWidth(UiKit.dp(MainActivity.this, 1));
            areaPaint.setColor(Color.argb(42, Color.red(UiKit.ACCENT), Color.green(UiKit.ACCENT), Color.blue(UiKit.ACCENT)));
            areaPaint.setStyle(Paint.Style.FILL);
            linePaint.setColor(UiKit.ACCENT);
            linePaint.setStyle(Paint.Style.STROKE);
            linePaint.setStrokeWidth(UiKit.dp(MainActivity.this, 2));
            linePaint.setStrokeCap(Paint.Cap.ROUND);
            linePaint.setStrokeJoin(Paint.Join.ROUND);
            pointPaint.setColor(UiKit.ACCENT);
            pointPaint.setStyle(Paint.Style.FILL);
            setContentDescription("Gráfico de emissões WAS1 por período");
        }

        void setValues(int[] next) {
            values = next == null ? new int[7] : next.clone();
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float left = UiKit.dp(MainActivity.this, 5);
            float right = getWidth() - UiKit.dp(MainActivity.this, 5);
            float top = UiKit.dp(MainActivity.this, 9);
            float bottom = getHeight() - UiKit.dp(MainActivity.this, 10);
            if (right <= left || bottom <= top) return;

            float middle = (top + bottom) / 2f;
            canvas.drawLine(left, top, right, top, gridPaint);
            canvas.drawLine(left, middle, right, middle, gridPaint);
            canvas.drawLine(left, bottom, right, bottom, gridPaint);

            int max = 1;
            for (int value : values) max = Math.max(max, value);
            float step = (right - left) / Math.max(1, values.length - 1);
            Path line = new Path();
            Path area = new Path();
            area.moveTo(left, bottom);
            for (int i = 0; i < values.length; i++) {
                float x = left + step * i;
                float y = bottom - ((bottom - top) * values[i] / (float) max);
                if (i == 0) line.moveTo(x, y); else line.lineTo(x, y);
                area.lineTo(x, y);
            }
            area.lineTo(right, bottom);
            area.close();
            canvas.drawPath(area, areaPaint);
            canvas.drawPath(line, linePaint);
            float radius = UiKit.dp(MainActivity.this, 3);
            for (int i = 0; i < values.length; i++) {
                float x = left + step * i;
                float y = bottom - ((bottom - top) * values[i] / (float) max);
                canvas.drawCircle(x, y, radius, pointPaint);
            }
        }
    }

    private void refreshGenerate() {
        int total = vault.totalCount();
        int issued = vault.issuedCount();
        int remain = vault.remainingCount();
        statIssuedTv.setText(String.valueOf(issued));
        statRemainTv.setText(String.valueOf(remain));
        statTotalTv.setText(String.valueOf(total));
        if (issuedChartView != null) issuedChartView.setValues(buildChartValues(chartRange));

        final float ratio = total > 0 ? Math.min(1f, (float) issued / (float) total) : 0f;
        final View parent = (View) progressFill.getParent();
        parent.post(new Runnable() {
            @Override
            public void run() {
                int w = parent.getWidth();
                ViewGroup.LayoutParams lp = progressFill.getLayoutParams();
                lp.width = Math.round(w * ratio);
                progressFill.setLayoutParams(lp);
            }
        });

        orderPillTv.setText("Ordem: " + vault.describeOrderShort());
        int nextIdx = vault.peekNextIndex();
        if (nextIdx >= 0) {
            nextPillTv.setText("Próxima: #" + (nextIdx + 1));
            generateBtn.setEnabled(true);
            generateBtn.setAlpha(1f);
            generateBtn.setText("Gerar próxima chave (#" + (nextIdx + 1) + ")");
        } else {
            nextPillTv.setText("Lote esgotado");
            generateBtn.setEnabled(false);
            generateBtn.setAlpha(0.5f);
            generateBtn.setText("Todas as chaves foram emitidas");
        }

        verifiedPillTv.setText(vault.officialVerified
                ? "Lote oficial verificado (" + vault.sourceLabel + ")"
                : "Lote importado (" + vault.sourceLabel + ")");

        if (vault.lastIssuedIndex >= 0 && vault.getIssued(vault.lastIssuedIndex) != null) {
            VaultModel.IssuedEntry e = vault.getIssued(vault.lastIssuedIndex);
            resultCard.setVisibility(View.VISIBLE);
            resultMetaTv.setText("ÚLTIMA EMITIDA  •  CHAVE #" + (e.index + 1)
                    + (e.issuedAtMs > 0 ? "  •  " + dateFmt.format(new Date(e.issuedAtMs)) : ""));
            if (e.note.isEmpty()) {
                resultNoteTv.setVisibility(View.GONE);
            } else {
                resultNoteTv.setVisibility(View.VISIBLE);
                resultNoteTv.setText("Cliente/nota: " + e.note);
            }
            resultKeyTv.setText(vault.getKey(e.index));
        } else {
            resultCard.setVisibility(View.GONE);
        }
    }

    private void onGenerateClick() {
        String note = noteInput.getText().toString();
        VaultModel.IssueResult res = vault.issueNext(note, System.currentTimeMillis());
        if (res == null) {
            toast("Todas as chaves deste lote já foram emitidas.");
            refreshGenerate();
            return;
        }
        if (!persistVault()) {
            vault.unissue(res.index);
            return;
        }
        noteInput.setText("");
        refreshGenerate();
        toast("Chave #" + (res.index + 1) + " emitida.");
    }

    // =========================================================================
    // ABA HISTORICO
    // =========================================================================

    private LinearLayout buildHistoryView() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = UiKit.dp(this, 16);
        col.setPadding(p, UiKit.dp(this, 12), p, 0);

        historySearchEt = UiKit.input(this, "Buscar por cliente, #número ou chave...");
        historySearchEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refreshHistory(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        col.addView(historySearchEt, UiKit.matchWrap());

        historyCountTv = UiKit.label(this, "0 emitidas", 12f, UiKit.TEXT_MUTED, false);
        col.addView(historyCountTv, UiKit.matchWrapTop(this, 8));

        historyEmptyTv = UiKit.label(this, "Nenhuma chave emitida ainda.", 13.5f, UiKit.TEXT_MUTED, false);
        historyEmptyTv.setGravity(Gravity.CENTER);
        historyEmptyTv.setPadding(0, UiKit.dp(this, 40), 0, 0);
        historyEmptyTv.setVisibility(View.GONE);
        col.addView(historyEmptyTv, UiKit.matchWrap());

        historyListView = new ListView(this);
        historyListView.setDivider(new ColorDrawable(UiKit.BG_CANVAS));
        historyListView.setDividerHeight(UiKit.dp(this, 10));
        historyListView.setSelector(new ColorDrawable(0));
        historyListView.setClipToPadding(false);
        historyListView.setPadding(0, UiKit.dp(this, 10), 0, UiKit.dp(this, 20));
        historyAdapter = new HistoryAdapter();
        historyListView.setAdapter(historyAdapter);
        col.addView(historyListView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        return col;
    }

    private void refreshHistory() {
        String q = historySearchEt.getText().toString();
        filteredHistory.clear();
        filteredHistory.addAll(vault.getHistorySorted(q));
        int totalIssued = vault.issuedCount();
        if (q.trim().isEmpty()) {
            historyCountTv.setText(totalIssued + " chave" + (totalIssued == 1 ? "" : "s") + " emitida" + (totalIssued == 1 ? "" : "s"));
        } else {
            historyCountTv.setText(filteredHistory.size() + " resultado" + (filteredHistory.size() == 1 ? "" : "s") + " de " + totalIssued);
        }
        historyEmptyTv.setVisibility(filteredHistory.isEmpty() ? View.VISIBLE : View.GONE);
        historyEmptyTv.setText(totalIssued == 0 ? "Nenhuma chave emitida ainda." : "Nenhum resultado para a busca.");
        historyAdapter.notifyDataSetChanged();
    }

    private final class HistoryAdapter extends BaseAdapter {
        @Override public int getCount() { return filteredHistory.size(); }
        @Override public Object getItem(int position) { return filteredHistory.get(position); }
        @Override public long getItemId(int position) { return filteredHistory.get(position).index; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            final VaultModel.IssuedEntry entry = filteredHistory.get(position);
            final String key = vault.getKey(entry.index);

            LinearLayout card = UiKit.card(MainActivity.this, 14);
            String meta = "#" + (entry.index + 1)
                    + (entry.issuedAtMs > 0 ? "  •  " + dateFmt.format(new Date(entry.issuedAtMs)) : "");
            card.addView(UiKit.label(MainActivity.this, meta, 11.5f, UiKit.TEXT_MUTED, true));

            TextView noteTv = UiKit.label(MainActivity.this,
                    entry.note.isEmpty() ? "Sem observação" : entry.note,
                    13.5f,
                    entry.note.isEmpty() ? UiKit.TEXT_MUTED : UiKit.TEXT_PRIMARY,
                    !entry.note.isEmpty());
            card.addView(noteTv, UiKit.matchWrapTop(MainActivity.this, 3));

            TextView keyTv = new TextView(MainActivity.this);
            keyTv.setText(key);
            keyTv.setTextColor(UiKit.TEXT_SECONDARY);
            keyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
            keyTv.setTypeface(Typeface.MONOSPACE);
            card.addView(keyTv, UiKit.matchWrapTop(MainActivity.this, 6));

            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            card.addView(row, UiKit.matchWrapTop(MainActivity.this, 10));

            Button bCopy = UiKit.secondaryButton(MainActivity.this, "Copiar", 36);
            bCopy.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            bCopy.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { copyKey(key); }
            });

            Button bWa = UiKit.secondaryButton(MainActivity.this, "WhatsApp", 36);
            bWa.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            bWa.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { shareWhatsApp(key); }
            });

            Button bEdit = UiKit.secondaryButton(MainActivity.this, "Opções", 36);
            bEdit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            bEdit.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showHistoryOptions(entry); }
            });

            row.addView(bCopy, UiKit.weightWrap(1f));
            row.addView(UiKit.spacer(MainActivity.this, 8, 1));
            row.addView(bWa, UiKit.weightWrap(1f));
            row.addView(UiKit.spacer(MainActivity.this, 8, 1));
            row.addView(bEdit, UiKit.weightWrap(1f));

            return card;
        }
    }

    private void showHistoryOptions(final VaultModel.IssuedEntry entry) {
        String[] opts = new String[] {
                "Editar cliente / observação",
                "Desmarcar como emitida (devolver ao lote)"
        };
        new AlertDialog.Builder(this)
                .setTitle("Chave #" + (entry.index + 1))
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            showEditNoteDialog(entry);
                        } else {
                            confirmUnissue(entry);
                        }
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void showEditNoteDialog(final VaultModel.IssuedEntry entry) {
        final EditText et = UiKit.input(this, "Cliente / observação");
        et.setText(entry.note);
        et.setSelection(et.getText().length());
        FrameLayout wrap = dialogPad(et);
        new AlertDialog.Builder(this)
                .setTitle("Observação — Chave #" + (entry.index + 1))
                .setView(wrap)
                .setPositiveButton("Salvar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        vault.updateNote(entry.index, et.getText().toString());
                        persistVault();
                        refreshHistory();
                        refreshGenerate();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void confirmUnissue(final VaultModel.IssuedEntry entry) {
        new AlertDialog.Builder(this)
                .setTitle("Desmarcar chave #" + (entry.index + 1) + "?")
                .setMessage("Faça isso apenas se a chave não foi enviada a nenhum cliente. Ela voltará a ficar disponível para emissão.")
                .setPositiveButton("Desmarcar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        vault.unissue(entry.index);
                        persistVault();
                        refreshHistory();
                        refreshGenerate();
                        toast("Chave #" + (entry.index + 1) + " devolvida ao lote.");
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // =========================================================================
    // ABA AJUSTES
    // =========================================================================

    private ScrollView buildSettingsView() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = UiKit.dp(this, 16);
        body.setPadding(p, p, p, p);
        sv.addView(body, UiKit.matchWrap());

        // Ordem de emissao
        LinearLayout ordCard = UiKit.card(this, 16);
        body.addView(ordCard, UiKit.matchWrap());
        ordCard.addView(UiKit.label(this, "Ordem de emissão & PC", 14.5f, UiKit.TEXT_PRIMARY, true));
        settingsOrderSummaryTv = UiKit.label(this, "", 12.5f, UiKit.TEXT_MUTED, false);
        ordCard.addView(settingsOrderSummaryTv, UiKit.matchWrapTop(this, 4));

        Button changeOrderBtn = UiKit.secondaryButton(this, "Alterar ordem / número inicial", 42);
        changeOrderBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showOrderDialog(); }
        });
        ordCard.addView(changeOrderBtn, UiKit.matchWrapTop(this, 10));

        Button markRangeBtn = UiKit.secondaryButton(this, "Marcar faixa como já emitida (ex.: PC)", 42);
        markRangeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMarkRangeDialog(); }
        });
        ordCard.addView(markRangeBtn, UiKit.matchWrapTop(this, 8));

        Button markOneBtn = UiKit.secondaryButton(this, "Marcar uma chave específica", 42);
        markOneBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMarkKeyDialog(); }
        });
        ordCard.addView(markOneBtn, UiKit.matchWrapTop(this, 8));

        // Backup
        LinearLayout bakCard = UiKit.card(this, 16);
        body.addView(bakCard, UiKit.matchWrapTop(this, 14));
        bakCard.addView(UiKit.label(this, "Backup de chaves emitidas", 14.5f, UiKit.TEXT_PRIMARY, true));
        bakCard.addView(UiKit.label(this,
                "O backup exporta apenas as chaves já emitidas (com data e observação). As chaves livres nunca são exportadas.",
                12f, UiKit.TEXT_MUTED, false), UiKit.matchWrapTop(this, 3));

        Button expJsonBtn = UiKit.secondaryButton(this, "Exportar backup (.json)", 42);
        expJsonBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { createExportFile("was-keygen-backup.json", "application/json", REQ_EXPORT_JSON); }
        });
        bakCard.addView(expJsonBtn, UiKit.matchWrapTop(this, 10));

        Button expTxtBtn = UiKit.secondaryButton(this, "Exportar lista legível (.txt)", 42);
        expTxtBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { createExportFile("was-keygen-emitidas.txt", "text/plain", REQ_EXPORT_TXT); }
        });
        bakCard.addView(expTxtBtn, UiKit.matchWrapTop(this, 8));

        Button impBakBtn = UiKit.secondaryButton(this, "Importar backup (.json ou .txt)", 42);
        impBakBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                suppressNextAutoLock = true;
                Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                it.addCategory(Intent.CATEGORY_OPENABLE);
                it.setType("*/*");
                startActivityForResult(it, REQ_IMPORT_BACKUP);
            }
        });
        bakCard.addView(impBakBtn, UiKit.matchWrapTop(this, 8));

        // Seguranca e preferencias
        LinearLayout secCard = UiKit.card(this, 16);
        body.addView(secCard, UiKit.matchWrapTop(this, 14));
        secCard.addView(UiKit.label(this, "Segurança e preferências", 14.5f, UiKit.TEXT_PRIMARY, true));

        Button pinBtn = UiKit.secondaryButton(this, "Alterar PIN (4 a 6 dígitos)", 42);
        pinBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showChangePinDialog(); }
        });
        secCard.addView(pinBtn, UiKit.matchWrapTop(this, 10));

        secureCheck = new CheckBox(this);
        secureCheck.setText("Bloquear capturas de tela (recomendado)");
        secureCheck.setTextColor(UiKit.TEXT_PRIMARY);
        secureCheck.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        secureCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (vault.secureScreen != isChecked) {
                    vault.secureScreen = isChecked;
                    applySecureFlag();
                    persistVault();
                }
            }
        });
        secCard.addView(secureCheck, UiKit.matchWrapTop(this, 10));

        waTplCheck = new CheckBox(this);
        waTplCheck.setText("Incluir mensagem pronta ao enviar no WhatsApp");
        waTplCheck.setTextColor(UiKit.TEXT_PRIMARY);
        waTplCheck.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        waTplCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (vault.whatsappTemplate != isChecked) {
                    vault.whatsappTemplate = isChecked;
                    persistVault();
                }
            }
        });
        secCard.addView(waTplCheck, UiKit.matchWrapTop(this, 4));

        // Lote
        LinearLayout batchCard = UiKit.card(this, 16);
        body.addView(batchCard, UiKit.matchWrapTop(this, 14));
        batchCard.addView(UiKit.label(this, "Lote carregado", 14.5f, UiKit.TEXT_PRIMARY, true));
        settingsBatchInfoTv = UiKit.label(this, "", 12.5f, UiKit.TEXT_MUTED, false);
        batchCard.addView(settingsBatchInfoTv, UiKit.matchWrapTop(this, 4));

        Button reimpBtn = UiKit.secondaryButton(this, "Reimportar / trocar lote", 42);
        reimpBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openBatchPicker(); }
        });
        batchCard.addView(reimpBtn, UiKit.matchWrapTop(this, 10));

        Button wipeBtn = UiKit.dangerButton(this, "Apagar lote e histórico deste celular", 42);
        wipeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmWipe(); }
        });
        batchCard.addView(wipeBtn, UiKit.matchWrapTop(this, 8));

        TextView ver = UiKit.label(this, "WAS Keygen v1.1.0  •  online + offline  •  sem token embutido", 11.5f, UiKit.TEXT_MUTED, false);
        ver.setGravity(Gravity.CENTER);
        body.addView(ver, UiKit.matchWrapTop(this, 14));

        return sv;
    }

    private void refreshSettings() {
        String modeDesc;
        switch (vault.orderMode) {
            case VaultModel.MODE_FORWARD: modeDesc = "Do #1 para cima (mesma ordem do PC)"; break;
            case VaultModel.MODE_CUSTOM_UP: modeDesc = "A partir do #" + vault.customStartNumber + " subindo ↑"; break;
            case VaultModel.MODE_CUSTOM_DOWN: modeDesc = "A partir do #" + vault.customStartNumber + " descendo ↓"; break;
            default: modeDesc = "Do #" + vault.totalCount() + " para baixo (evita colisão com o PC)"; break;
        }
        settingsOrderSummaryTv.setText("Atual: " + modeDesc);
        secureCheck.setChecked(vault.secureScreen);
        waTplCheck.setChecked(vault.whatsappTemplate);
        settingsBatchInfoTv.setText(vault.totalCount() + " chaves (" + vault.issuedCount() + " emitidas, "
                + vault.remainingCount() + " restantes)\nOrigem: " + vault.sourceLabel
                + (vault.officialVerified ? "  •  SHA-256 oficial verificado" : ""));
    }

    // =========================================================================
    // DIALOGOS DE AJUSTES
    // =========================================================================

    private void showOrderDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        final RadioGroup rg = new RadioGroup(this);
        final RadioButton rbRev = makeRadio("Do #2000 para baixo (recomendado com PC)");
        final RadioButton rbFwd = makeRadio("Do #1 para cima (mesma ordem do PC)");
        final RadioButton rbUp = makeRadio("Personalizado — subindo ↑");
        final RadioButton rbDown = makeRadio("Personalizado — descendo ↓");
        rg.addView(rbRev); rg.addView(rbFwd); rg.addView(rbUp); rg.addView(rbDown);
        box.addView(rg);

        final EditText startEt = UiKit.input(this, "Número inicial (1 a " + vault.totalCount() + ")");
        startEt.setInputType(InputType.TYPE_CLASS_NUMBER);
        startEt.setText(String.valueOf(vault.customStartNumber));
        startEt.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        box.addView(startEt, UiKit.matchWrapTop(this, 8));

        if (vault.orderMode == VaultModel.MODE_FORWARD) rbFwd.setChecked(true);
        else if (vault.orderMode == VaultModel.MODE_CUSTOM_UP) rbUp.setChecked(true);
        else if (vault.orderMode == VaultModel.MODE_CUSTOM_DOWN) rbDown.setChecked(true);
        else rbRev.setChecked(true);

        Runnable syncVis = new Runnable() {
            @Override public void run() {
                startEt.setVisibility((rbUp.isChecked() || rbDown.isChecked()) ? View.VISIBLE : View.GONE);
            }
        };
        syncVis.run();
        rg.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(RadioGroup g, int id) { syncVis.run(); }
        });

        new AlertDialog.Builder(this)
                .setTitle("Ordem de emissão")
                .setView(dialogPad(box))
                .setPositiveButton("Salvar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (rbFwd.isChecked()) vault.orderMode = VaultModel.MODE_FORWARD;
                        else if (rbUp.isChecked()) vault.orderMode = VaultModel.MODE_CUSTOM_UP;
                        else if (rbDown.isChecked()) vault.orderMode = VaultModel.MODE_CUSTOM_DOWN;
                        else vault.orderMode = VaultModel.MODE_REVERSE;
                        int n = parseIntSafe(startEt.getText().toString(), vault.customStartNumber);
                        vault.customStartNumber = Math.max(1, Math.min(Math.max(1, vault.totalCount()), n));
                        persistVault();
                        refreshSettings();
                        refreshGenerate();
                        toast("Ordem atualizada.");
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void showMarkRangeDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(UiKit.label(this,
                "Se você já emitiu chaves no PC (por exemplo, da #1 até a #50), marque aqui para o celular nunca repeti-las.",
                12.5f, UiKit.TEXT_SECONDARY, false));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final EditText fromEt = UiKit.input(this, "De (ex.: 1)");
        fromEt.setInputType(InputType.TYPE_CLASS_NUMBER);
        fromEt.setText("1");
        final EditText toEt = UiKit.input(this, "Até (ex.: 50)");
        toEt.setInputType(InputType.TYPE_CLASS_NUMBER);
        row.addView(fromEt, UiKit.weightWrap(1f));
        row.addView(UiKit.spacer(this, 8, 1));
        row.addView(toEt, UiKit.weightWrap(1f));
        box.addView(row, UiKit.matchWrapTop(this, 10));

        final EditText noteEt = UiKit.input(this, "Observação (ex.: Emitida no PC)");
        noteEt.setText("Emitida no PC");
        box.addView(noteEt, UiKit.matchWrapTop(this, 8));

        new AlertDialog.Builder(this)
                .setTitle("Marcar faixa como emitida")
                .setView(dialogPad(box))
                .setPositiveButton("Marcar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        int a = parseIntSafe(fromEt.getText().toString(), -1);
                        int b = parseIntSafe(toEt.getText().toString(), -1);
                        if (a < 1 || b < 1) {
                            toast("Informe números válidos (1 a " + vault.totalCount() + ").");
                            return;
                        }
                        int added = vault.markRangeIssued(a, b, noteEt.getText().toString(), System.currentTimeMillis());
                        persistVault();
                        refreshSettings();
                        refreshGenerate();
                        toast(added + " chave" + (added == 1 ? "" : "s") + " marcada" + (added == 1 ? "" : "s") + " como emitida" + (added == 1 ? "" : "s") + ".");
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void showMarkKeyDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        final EditText keyEt = UiKit.input(this, "Cole a chave WAS1-...");
        keyEt.setTypeface(Typeface.MONOSPACE);
        box.addView(keyEt, UiKit.matchWrap());
        final EditText noteEt = UiKit.input(this, "Observação (ex.: Emitida no PC)");
        noteEt.setText("Emitida no PC");
        box.addView(noteEt, UiKit.matchWrapTop(this, 8));

        new AlertDialog.Builder(this)
                .setTitle("Marcar chave específica")
                .setView(dialogPad(box))
                .setPositiveButton("Marcar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        int idx = vault.markSpecificKey(keyEt.getText().toString(), noteEt.getText().toString(), System.currentTimeMillis());
                        if (idx < 0) {
                            toast("Chave não encontrada neste lote.");
                            return;
                        }
                        persistVault();
                        refreshSettings();
                        refreshGenerate();
                        toast("Chave #" + (idx + 1) + " marcada como emitida.");
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void showChangePinDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        final EditText curEt = makePinEdit("PIN atual");
        final EditText newEt = makePinEdit("Novo PIN (4 a 6 dígitos)");
        final EditText repEt = makePinEdit("Confirmar novo PIN");
        box.addView(curEt, UiKit.matchWrap());
        box.addView(newEt, UiKit.matchWrapTop(this, 8));
        box.addView(repEt, UiKit.matchWrapTop(this, 8));

        new AlertDialog.Builder(this)
                .setTitle("Alterar PIN")
                .setView(dialogPad(box))
                .setPositiveButton("Salvar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        final String cur = curEt.getText().toString().trim();
                        final String nw = newEt.getText().toString().trim();
                        final String rep = repEt.getText().toString().trim();
                        if (!PinStore.isValidPinFormat(nw)) {
                            toast("O novo PIN deve ter entre 4 e 6 dígitos numéricos.");
                            return;
                        }
                        if (!nw.equals(rep)) {
                            toast("A confirmação do novo PIN não confere.");
                            return;
                        }
                        final PinStore.PinRecord currentRec = pinRecord;
                        bg.execute(new Runnable() {
                            @Override
                            public void run() {
                                boolean ok = PinStore.verify(cur, currentRec);
                                final PinStore.PinRecord created = ok ? PinStore.createRecord(nw) : null;
                                main.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (created == null) {
                                            toast("PIN atual incorreto.");
                                            return;
                                        }
                                        storage.savePin(created);
                                        pinRecord = created;
                                        toast("PIN atualizado com sucesso.");
                                    }
                                });
                            }
                        });
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private EditText makePinEdit(String hint) {
        EditText et = UiKit.input(this, hint);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(PinStore.MAX_PIN_LENGTH)});
        return et;
    }

    private void confirmWipe() {
        new AlertDialog.Builder(this)
                .setTitle("Apagar todos os dados?")
                .setMessage("Isso remove o lote de chaves e o histórico de emissões salvos neste celular. Faça um backup antes se desejar.")
                .setPositiveButton("Apagar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        vault.clearAll();
                        storage.deleteVault();
                        refreshShell();
                        toast("Dados removidos deste aparelho.");
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private FrameLayout dialogPad(View child) {
        FrameLayout fl = new FrameLayout(this);
        int h = UiKit.dp(this, 20);
        int v = UiKit.dp(this, 10);
        fl.setPadding(h, v, h, v);
        fl.addView(child, UiKit.matchWrap());
        return fl;
    }

    // =========================================================================
    // IMPORTACAO / EXPORTACAO VIA SAF (ZERO PERMISSOES)
    // =========================================================================

    private void openBatchPicker() {
        suppressNextAutoLock = true;
        Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        it.setType("*/*");
        startActivityForResult(it, REQ_IMPORT_BATCH);
    }

    private void createExportFile(String suggestedName, String mime, int reqCode) {
        suppressNextAutoLock = true;
        Intent it = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        it.setType(mime);
        it.putExtra(Intent.EXTRA_TITLE, suggestedName);
        startActivityForResult(it, reqCode);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        suppressNextAutoLock = false;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();

        if (requestCode == REQ_IMPORT_BATCH) {
            handleImportBatch(uri);
        } else if (requestCode == REQ_IMPORT_BACKUP) {
            handleImportBackup(uri);
        } else if (requestCode == REQ_EXPORT_JSON) {
            writeExport(uri, vault.toIssuedBackupJson(System.currentTimeMillis()), "Backup JSON salvo.");
        } else if (requestCode == REQ_EXPORT_TXT) {
            writeExport(uri, vault.toIssuedTxt(), "Lista TXT salva.");
        }
    }

    private void handleImportBatch(final Uri uri) {
        final String name = queryDisplayName(uri);
        final boolean wasEmpty = !vault.hasKeys();
        final int chosenMode = pendingImportMode;
        final int chosenStart = pendingImportStart;
        toast("Lendo " + name + "...");
        bg.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final KeyParser.Result res;
                    InputStream in = getContentResolver().openInputStream(uri);
                    if (in == null) throw new IOException("Não foi possível abrir o arquivo.");
                    try {
                        res = KeyParser.parseStream(in, name);
                    } finally {
                        try { in.close(); } catch (IOException ignored) { }
                    }
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            vault.loadBatch(res.keys, res.officialVerified, res.sourceLabel);
                            if (wasEmpty) {
                                vault.orderMode = chosenMode;
                                vault.customStartNumber = chosenStart;
                            }
                            if (persistVault()) {
                                activeTab = TAB_GENERATE;
                                refreshShell();
                                showInfo("Lote importado",
                                        res.keys.size() + " chaves carregadas de \"" + res.sourceLabel + "\".\n"
                                                + (res.officialVerified
                                                ? "Assinatura SHA-256 do Keygen.exe oficial confirmada."
                                                : "Arquivo validado no formato WAS1 (2.000 chaves únicas)."));
                            }
                        }
                    });
                } catch (final Exception e) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            showInfo("Não foi possível importar", e.getMessage());
                        }
                    });
                }
            }
        });
    }

    private void handleImportBackup(final Uri uri) {
        bg.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    InputStream in = getContentResolver().openInputStream(uri);
                    if (in == null) throw new IOException("Não foi possível abrir o arquivo.");
                    final byte[] bytes;
                    try {
                        bytes = KeyParser.readLimited(in, 16 * 1024 * 1024);
                    } finally {
                        try { in.close(); } catch (IOException ignored) { }
                    }
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                VaultModel.BackupImportResult r = vault.importIssuedBackup(bytes, System.currentTimeMillis());
                                persistVault();
                                refreshSettings();
                                refreshGenerate();
                                refreshHistory();
                                showInfo("Backup importado",
                                        "Novas chaves marcadas: " + r.added
                                                + "\nNotas atualizadas: " + r.updatedNotes
                                                + (r.ignoredUnknown > 0 ? "\nIgnoradas (fora deste lote): " + r.ignoredUnknown : ""));
                            } catch (Exception e) {
                                showInfo("Erro no backup", e.getMessage());
                            }
                        }
                    });
                } catch (final Exception e) {
                    main.post(new Runnable() {
                        @Override public void run() { showInfo("Erro no backup", e.getMessage()); }
                    });
                }
            }
        });
    }

    private void writeExport(Uri uri, String content, String okMsg) {
        try {
            OutputStream out = getContentResolver().openOutputStream(uri, "wt");
            if (out == null) throw new IOException("Não foi possível criar o arquivo.");
            try {
                out.write(content.getBytes(StandardCharsets.UTF_8));
                out.flush();
            } finally {
                try { out.close(); } catch (IOException ignored) { }
            }
            toast(okMsg);
        } catch (Exception e) {
            showInfo("Erro ao exportar", e.getMessage());
        }
    }

    private String queryDisplayName(Uri uri) {
        Cursor c = null;
        try {
            c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.trim().isEmpty()) return n.trim();
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        String last = uri.getLastPathSegment();
        return (last == null || last.isEmpty()) ? "arquivo" : last;
    }

    // =========================================================================
    // UTILITARIOS (CLIPBOARD, WHATSAPP, PERSISTENCIA)
    // =========================================================================

    private void copyKey(String key) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("Chave WAS A SENDER", key));
            toast("Chave copiada!");
        }
    }

    private void shareWhatsApp(String key) {
        shareText(vault.buildShareMessage(key), "Enviar chave");
    }

    private void shareOnlineLicense(String key, String planLabel) {
        String text = "Sua licença WAS A SENDER (" + planLabel + "): \n\n" + key
                + "\n\nA validade começa na primeira ativação online.";
        shareText(text, "Enviar licença online");
    }

    private void shareText(String text, String chooserTitle) {
        suppressNextAutoLock = true;
        String[] pkgs = new String[]{"com.whatsapp", "com.whatsapp.w4b"};
        for (int i = 0; i < pkgs.length; i++) {
            Intent it = new Intent(Intent.ACTION_SEND);
            it.setType("text/plain");
            it.putExtra(Intent.EXTRA_TEXT, text);
            it.setPackage(pkgs[i]);
            if (it.resolveActivity(getPackageManager()) != null) {
                try {
                    startActivity(it);
                    return;
                } catch (ActivityNotFoundException ignored) { }
            }
        }
        Intent fallback = new Intent(Intent.ACTION_SEND);
        fallback.setType("text/plain");
        fallback.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(fallback, chooserTitle));
    }

    private boolean persistVault() {
        try {
            storage.saveVault(vault);
            return true;
        } catch (IOException e) {
            showInfo("Erro ao salvar", e.getMessage());
            return false;
        }
    }

    private void showInfo(String title, String message) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message == null ? "Erro inesperado." : message)
                .setPositiveButton("OK", null)
                .show();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private static int parseIntSafe(String s, int def) {
        try {
            return Integer.parseInt(s == null ? "" : s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
