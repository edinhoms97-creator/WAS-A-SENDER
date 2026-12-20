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
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.Shader;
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
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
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
    private Switch secureCheck;
    private Switch waTplCheck;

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
        wrap.setBackground(UiKit.screenBackground(this));
        int horizontal = UiKit.dp(this, 20);
        wrap.setPadding(horizontal, UiKit.dp(this, 14), horizontal, UiKit.dp(this, 14));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView badge = UiKit.badgeW(this, 36, 0f, 12f);
        header.addView(badge);
        header.addView(UiKit.spacer(this, 9, 1));

        LinearLayout identity = new LinearLayout(this);
        identity.setOrientation(LinearLayout.VERTICAL);
        identity.addView(UiKit.label(this, "WAS A SENDER", 14f, UiKit.TEXT_PRIMARY, true));
        identity.addView(UiKit.label(this, "Ativação de licença  •  Acesso seguro", 10f,
                UiKit.TEXT_MUTED, false));
        header.addView(identity, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(UiKit.accentBadge(this, "Cofre AES-256"));
        wrap.addView(header, UiKit.matchWrap());

        wrap.addView(new View(this), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER_HORIZONTAL);

        FrameLayout lockBadge = new FrameLayout(this);
        lockBadge.setBackground(UiKit.box(this, Color.parseColor("#2e909292"),
                Color.parseColor("#61c8caca"), 1, 99));
        ImageView lockIcon = new ImageView(this);
        lockIcon.setImageResource(R.drawable.ic_lock);
        lockIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams iconParams = new FrameLayout.LayoutParams(
                UiKit.dp(this, 26), UiKit.dp(this, 26), Gravity.CENTER);
        lockBadge.addView(lockIcon, iconParams);
        center.addView(lockBadge, new LinearLayout.LayoutParams(
                UiKit.dp(this, 60), UiKit.dp(this, 60)));

        TextView prompt = UiKit.label(this, "Digite o PIN de acesso", 18f, UiKit.TEXT_PRIMARY, true);
        prompt.setGravity(Gravity.CENTER);
        center.addView(prompt, UiKit.matchWrapTop(this, 13));

        TextView security = UiKit.label(this, "Protegido por PBKDF2-HMAC-SHA256", 11f,
                UiKit.TEXT_SECONDARY, false);
        security.setGravity(Gravity.CENTER);
        center.addView(security, UiKit.matchWrapTop(this, 3));

        dotsRow = new LinearLayout(this);
        dotsRow.setOrientation(LinearLayout.HORIZONTAL);
        dotsRow.setGravity(Gravity.CENTER);
        center.addView(dotsRow, UiKit.matchWrapTop(this, 18));

        lockStatusTv = UiKit.label(this, " ", 11f, UiKit.TEXT_MUTED, false);
        lockStatusTv.setGravity(Gravity.CENTER);
        center.addView(lockStatusTv, UiKit.matchWrapTop(this, 5));
        wrap.addView(center, UiKit.matchWrap());

        wrap.addView(new View(this), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        String[][] rows = new String[][] {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"C", "0", "⌫"}
        };
        LinearLayout padBox = new LinearLayout(this);
        padBox.setOrientation(LinearLayout.VERTICAL);
        for (int r = 0; r < rows.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams rowParams = UiKit.matchWrap();
            if (r > 0) rowParams.topMargin = UiKit.dp(this, 9);
            padBox.addView(row, rowParams);

            for (int c = 0; c < 3; c++) {
                final String key = rows[r][c];
                Button keyButton = new Button(this);
                keyButton.setText(key);
                keyButton.setAllCaps(false);
                keyButton.setStateListAnimator(null);
                boolean digit = key.length() == 1 && key.charAt(0) >= '0' && key.charAt(0) <= '9';
                keyButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, digit ? 19f : 15f);
                keyButton.setTextColor(digit ? UiKit.TEXT_PRIMARY : UiKit.TEXT_SECONDARY);
                keyButton.setTypeface(Typeface.DEFAULT, digit ? Typeface.BOLD : Typeface.NORMAL);
                keyButton.setBackground(UiKit.rippleBox(this,
                        digit ? UiKit.BG_CARD : UiKit.BG_INPUT,
                        digit ? UiKit.BORDER : UiKit.BORDER_STRONG,
                        1, 99, false));
                keyButton.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams keyParams = new LinearLayout.LayoutParams(
                        UiKit.dp(this, 60), UiKit.dp(this, 60));
                if (c > 0) keyParams.leftMargin = UiKit.dp(this, 15);
                keyButton.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) { onPinKey(key); }
                });
                row.addView(keyButton, keyParams);
            }
        }
        wrap.addView(padBox, UiKit.matchWrap());

        TextView footer = UiKit.label(this,
                "WAS Keygen v1.2.1  •  online + offline  •  sem token embutido",
                9.5f, UiKit.TEXT_MUTED, false);
        footer.setGravity(Gravity.CENTER);
        wrap.addView(footer, UiKit.matchWrapTop(this, 12));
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
        root.setBackground(UiKit.screenBackground(this));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 10),
                UiKit.dp(this, 16), UiKit.dp(this, 10));
        root.addView(header, UiKit.matchWrap());

        header.addView(UiKit.badgeW(this, 40, 0f, 12f));
        header.addView(UiKit.spacer(this, 10, 1));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout brandRow = new LinearLayout(this);
        brandRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView brandWas = UiKit.label(this, "WAS", 16f, UiKit.TEXT_PRIMARY, true);
        TextView brandKeygen = UiKit.label(this, " Keygen", 16f, UiKit.TEXT_SECONDARY, true);
        brandRow.addView(brandWas);
        brandRow.addView(brandKeygen);
        titleCol.addView(brandRow);
        titleCol.addView(UiKit.label(this, "Online + offline  •  Cofre AES-256", 10.5f,
                UiKit.TEXT_SECONDARY, false));
        header.addView(titleCol, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button lockBtn = UiKit.secondaryButton(this, "Bloquear", 34);
        lockBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        lockBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showLocked(); }
        });
        header.addView(lockBtn);

        root.addView(UiKit.divider(this, 0, 0));

        contentFrame = new FrameLayout(this);
        root.addView(contentFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        importView = buildImportView();
        generateView = buildGenerateView();
        onlineView = buildOnlineView();
        historyView = buildHistoryView();
        settingsView = buildSettingsView();

        FrameLayout.LayoutParams contentParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        contentFrame.addView(importView, contentParams);
        contentFrame.addView(generateView, contentParams);
        contentFrame.addView(onlineView, contentParams);
        contentFrame.addView(historyView, contentParams);
        contentFrame.addView(settingsView, contentParams);

        tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setGravity(Gravity.CENTER_VERTICAL);
        tabBar.setBackground(UiKit.navContainerBackground(this));
        int navPad = UiKit.dp(this, 5);
        tabBar.setPadding(navPad, navPad, navPad, navPad);
        int[] tabIcons = new int[] {
                R.drawable.ic_nav_home,
                R.drawable.ic_nav_online,
                R.drawable.ic_nav_history,
                R.drawable.ic_nav_settings
        };
        String[] tabLabels = new String[] {"Início", "Online", "Histórico", "Ajustes"};
        for (int i = 0; i < tabButtons.length; i++) {
            final int index = i;
            Button button = new Button(this);
            button.setText(i == activeTab ? tabLabels[i] : "");
            button.setAllCaps(false);
            button.setMaxLines(1);
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setStateListAnimator(null);
            button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            button.setTextColor(i == activeTab ? UiKit.TEXT_PRIMARY : UiKit.TEXT_MUTED);
            button.setGravity(Gravity.CENTER);
            button.setPadding(UiKit.dp(this, 8), 0, UiKit.dp(this, 8), 0);
            button.setCompoundDrawablePadding(UiKit.dp(this, 5));
            Drawable icon = getDrawable(tabIcons[i]).mutate();
            icon.setColorFilter(i == activeTab ? UiKit.ACCENT : UiKit.TEXT_MUTED, PorterDuff.Mode.SRC_IN);
            button.setCompoundDrawablesWithIntrinsicBounds(icon, null, null, null);
            button.setBackground(i == activeTab
                    ? UiKit.navSelectedBackground(this) : UiKit.navIdleBackground(this));
            button.setContentDescription(tabLabels[i]);
            button.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { selectTab(index); }
            });
            LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(
                    0, UiKit.dp(this, 42), 1f);
            if (i > 0) buttonParams.leftMargin = UiKit.dp(this, 3);
            tabButtons[i] = button;
            tabBar.addView(button, buttonParams);
        }
        LinearLayout.LayoutParams navParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        navParams.leftMargin = UiKit.dp(this, 12);
        navParams.rightMargin = UiKit.dp(this, 12);
        navParams.topMargin = UiKit.dp(this, 7);
        navParams.bottomMargin = UiKit.dp(this, 9);
        root.addView(tabBar, navParams);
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
            String[] labels = new String[] {"Início", "Online", "Histórico", "Ajustes"};
            button.setText(sel ? labels[i] : "");
            button.setTextColor(sel ? UiKit.TEXT_PRIMARY : UiKit.TEXT_MUTED);
            button.setBackground(sel
                    ? UiKit.navSelectedBackground(this) : UiKit.navIdleBackground(this));
            button.setCompoundDrawablePadding(sel ? UiKit.dp(this, 5) : 0);
            Drawable icon = button.getCompoundDrawables()[0];
            if (icon != null) {
                icon.mutate().setColorFilter(sel ? UiKit.ACCENT : UiKit.TEXT_MUTED, PorterDuff.Mode.SRC_IN);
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
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int padding = UiKit.dp(this, 16);
        body.setPadding(padding, UiKit.dp(this, 12), padding, UiKit.dp(this, 16));
        scroll.addView(body, UiKit.matchWrap());

        body.addView(UiKit.label(this, "Importar Lote", 18f, UiKit.TEXT_PRIMARY, true));
        body.addView(UiKit.label(this, "Offline WAS1 + Online Supabase", 10.5f,
                UiKit.TEXT_SECONDARY, false), UiKit.matchWrapTop(this, 3));

        LinearLayout securityCard = UiKit.glowCard(this, 13);
        body.addView(securityCard, UiKit.matchWrapTop(this, 12));
        LinearLayout securityHeader = new LinearLayout(this);
        securityHeader.setOrientation(LinearLayout.HORIZONTAL);
        securityHeader.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout securityIcon = new FrameLayout(this);
        securityIcon.setBackground(UiKit.box(this, Color.parseColor("#2e909292"),
                Color.parseColor("#56c8caca"), 1, 12));
        ImageView lock = new ImageView(this);
        lock.setImageResource(R.drawable.ic_lock);
        FrameLayout.LayoutParams lockParams = new FrameLayout.LayoutParams(
                UiKit.dp(this, 20), UiKit.dp(this, 20), Gravity.CENTER);
        securityIcon.addView(lock, lockParams);
        securityHeader.addView(securityIcon, new LinearLayout.LayoutParams(
                UiKit.dp(this, 38), UiKit.dp(this, 38)));
        securityHeader.addView(UiKit.spacer(this, 9, 1));
        LinearLayout securityTitle = new LinearLayout(this);
        securityTitle.setOrientation(LinearLayout.VERTICAL);
        securityTitle.addView(UiKit.label(this, "Cofre sem chaves embutidas", 11.5f,
                UiKit.TEXT_PRIMARY, true));
        securityTitle.addView(UiKit.label(this, "AES-256-GCM local", 10f,
                UiKit.ACCENT, false), UiKit.matchWrapTop(this, 2));
        securityHeader.addView(securityTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        securityCard.addView(securityHeader, UiKit.matchWrap());
        TextView securityCopy = UiKit.label(this,
                "Selecione seu Keygen.exe oficial (SHA-256 verificado), WAS-A-SENDER-MENSAGENS.zip ou um .txt com as 2.000 chaves. "
                        + "O lote fica criptografado apenas neste aparelho.",
                10.5f, UiKit.TEXT_SECONDARY, false);
        securityCopy.setLineSpacing(UiKit.dp(this, 2), 1f);
        securityCard.addView(securityCopy, UiKit.matchWrapTop(this, 8));

        LinearLayout orderCard = UiKit.card(this, 13);
        body.addView(orderCard, UiKit.matchWrapTop(this, 11));
        orderCard.addView(UiKit.label(this, "Ordem inicial de emissão", 12f,
                UiKit.TEXT_PRIMARY, true));
        orderCard.addView(UiKit.label(this,
                "A ordem reversa evita repetir chaves já emitidas no PC.",
                10f, UiKit.TEXT_MUTED, false), UiKit.matchWrapTop(this, 3));

        final RadioGroup group = new RadioGroup(this);
        group.setOrientation(RadioGroup.VERTICAL);
        final RadioButton reverse = makeRadio("Do #2000 para baixo  •  recomendado com PC");
        final RadioButton forward = makeRadio("Do #1 para cima  •  mesma ordem do PC");
        final RadioButton custom = makeRadio("Número específico  •  escolha o início");
        LinearLayout.LayoutParams radioParams = UiKit.matchWrapTop(this, 7);
        group.addView(reverse, radioParams);
        group.addView(forward, UiKit.matchWrapTop(this, 6));
        group.addView(custom, UiKit.matchWrapTop(this, 6));
        reverse.setChecked(true);
        orderCard.addView(group, UiKit.matchWrap());

        final LinearLayout customRow = new LinearLayout(this);
        customRow.setOrientation(LinearLayout.HORIZONTAL);
        customRow.setGravity(Gravity.CENTER_VERTICAL);
        customRow.setVisibility(View.GONE);
        final EditText startInput = UiKit.input(this, "Ex.: 1001");
        startInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        startInput.setText("1001");
        startInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        final Button directionButton = UiKit.secondaryButton(this, "Subindo ↑", 40);
        directionButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (pendingImportMode == VaultModel.MODE_CUSTOM_DOWN) {
                    pendingImportMode = VaultModel.MODE_CUSTOM_UP;
                    directionButton.setText("Subindo ↑");
                } else {
                    pendingImportMode = VaultModel.MODE_CUSTOM_DOWN;
                    directionButton.setText("Descendo ↓");
                }
            }
        });
        customRow.addView(startInput, UiKit.weightWrap(1f));
        customRow.addView(UiKit.spacer(this, 8, 1));
        customRow.addView(directionButton);
        orderCard.addView(customRow, UiKit.matchWrapTop(this, 8));

        group.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(RadioGroup radioGroup, int checkedId) {
                if (checkedId == reverse.getId()) {
                    pendingImportMode = VaultModel.MODE_REVERSE;
                    customRow.setVisibility(View.GONE);
                } else if (checkedId == forward.getId()) {
                    pendingImportMode = VaultModel.MODE_FORWARD;
                    customRow.setVisibility(View.GONE);
                } else {
                    pendingImportMode = VaultModel.MODE_CUSTOM_UP;
                    directionButton.setText("Subindo ↑");
                    customRow.setVisibility(View.VISIBLE);
                }
            }
        });

        Button importButton = UiKit.primaryButton(this, "Selecionar Keygen.exe / .txt / .zip", 48);
        importButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (custom.isChecked()) {
                    int number = parseIntSafe(startInput.getText().toString(), 1001);
                    pendingImportStart = Math.max(1, Math.min(KeyParser.EXPECTED_COUNT, number));
                }
                openBatchPicker();
            }
        });
        body.addView(importButton, UiKit.matchWrapTop(this, 11));

        Button pinButton = UiKit.secondaryButton(this, "Alterar PIN de acesso", 42);
        pinButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showChangePinDialog(); }
        });
        body.addView(pinButton, UiKit.matchWrapTop(this, 8));
        body.addView(buildOnlineIssueCard(), UiKit.matchWrapTop(this, 11));
        return scroll;
    }

    private LinearLayout buildOnlineIssueCard() {
        LinearLayout card = UiKit.featureCard(this, 14);
        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(UiKit.label(this, "Emitir Online sem Lote", 12f,
                UiKit.TEXT_PRIMARY, true), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        heading.addView(UiKit.successBadge(this, "HTTPS"));
        card.addView(heading, UiKit.matchWrap());
        card.addView(UiKit.label(this,
                "Teste (7 dias), 1m, 3m, 6m ou 12m direto via Supabase. A validade começa na primeira ativação.",
                10.5f, UiKit.TEXT_SECONDARY, false), UiKit.matchWrapTop(this, 5));
        Button issueOnline = UiKit.primaryButton(this, "Escolher plano online", 42);
        issueOnline.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showOnlineLicenseDialog(); }
        });
        card.addView(issueOnline, UiKit.matchWrapTop(this, 9));
        card.addView(UiKit.label(this,
                "O token administrativo é solicitado a cada emissão e não é salvo no aparelho.",
                9.5f, UiKit.TEXT_MUTED, false), UiKit.matchWrapTop(this, 6));
        return card;
    }

    private ScrollView buildOnlineView() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.TRANSPARENT);
        scroll.setClipToPadding(false);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int padding = UiKit.dp(this, 16);
        body.setPadding(padding, UiKit.dp(this, 12), padding, UiKit.dp(this, 16));
        scroll.addView(body, UiKit.matchWrap());

        body.addView(UiKit.label(this, "Licenças Online", 18f, UiKit.TEXT_PRIMARY, true));
        TextView subtitle = UiKit.label(this,
                "Emissão direta via Supabase HTTPS",
                10.5f, UiKit.TEXT_SECONDARY, false);
        body.addView(subtitle, UiKit.matchWrapTop(this, 2));

        LinearLayout endpointCard = UiKit.featureCard(this, 13);
        body.addView(endpointCard, UiKit.matchWrapTop(this, 12));
        LinearLayout endpointHeader = new LinearLayout(this);
        endpointHeader.setOrientation(LinearLayout.HORIZONTAL);
        endpointHeader.setGravity(Gravity.CENTER_VERTICAL);
        endpointHeader.addView(UiKit.label(this, "Endpoint Supabase", 12f,
                UiKit.TEXT_PRIMARY, true), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        endpointHeader.addView(UiKit.successBadge(this, "HTTPS"));
        endpointCard.addView(endpointHeader, UiKit.matchWrap());

        TextView endpointPath = UiKit.label(this, "/functions/v1/license-admin", 10f,
                UiKit.TEXT_MUTED, false);
        endpointPath.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
        endpointPath.setSingleLine(true);
        endpointPath.setEllipsize(android.text.TextUtils.TruncateAt.END);
        endpointCard.addView(endpointPath, UiKit.matchWrapTop(this, 6));

        TextView tokenCopy = UiKit.label(this,
                "O token administrativo é solicitado a cada emissão e nunca é salvo no celular.",
                10f, UiKit.TEXT_SECONDARY, false);
        tokenCopy.setLineSpacing(UiKit.dp(this, 1), 1f);
        endpointCard.addView(tokenCopy, UiKit.matchWrapTop(this, 5));

        LinearLayout plansCard = UiKit.card(this, 14);
        body.addView(plansCard, UiKit.matchWrapTop(this, 12));
        plansCard.addView(UiKit.label(this, "Selecione um plano", 12.5f,
                UiKit.TEXT_PRIMARY, true));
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
            row.setPadding(UiKit.dp(this, 9), UiKit.dp(this, 7),
                    UiKit.dp(this, 8), UiKit.dp(this, 7));
            row.setBackground(UiKit.rippleBox(this, UiKit.BG_INPUT,
                    UiKit.BORDER, 1, 12, false));

            TextView badge = UiKit.label(this, badges[i], 10f, UiKit.ACCENT, true);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(UiKit.box(this, UiKit.BG_ELEVATED,
                    UiKit.BORDER_STRONG, 1, 8));
            row.addView(badge, new LinearLayout.LayoutParams(
                    UiKit.dp(this, 38), UiKit.dp(this, 32)));

            LinearLayout description = new LinearLayout(this);
            description.setOrientation(LinearLayout.VERTICAL);
            description.setPadding(UiKit.dp(this, 9), 0, UiKit.dp(this, 5), 0);
            TextView planTitle = UiKit.label(this,
                    "Plano " + OnlineLicensePlans.labelAt(i), 11.5f,
                    UiKit.TEXT_PRIMARY, true);
            planTitle.setSingleLine(true);
            TextView planDetail = UiKit.label(this, details[i], 9.5f,
                    UiKit.TEXT_MUTED, false);
            planDetail.setMaxLines(2);
            planDetail.setEllipsize(android.text.TextUtils.TruncateAt.END);
            description.addView(planTitle);
            description.addView(planDetail, UiKit.matchWrapTop(this, 2));
            row.addView(description, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Button issue = UiKit.secondaryButton(this, "Emitir", 34);
            issue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            issue.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    showOnlineLicenseDialog(planIndex);
                }
            });
            row.addView(issue);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    showOnlineLicenseDialog(planIndex);
                }
            });
            plansCard.addView(row, UiKit.matchWrapTop(this, i == 0 ? 9 : 6));
        }

        LinearLayout lastCard = UiKit.glowCard(this, 14);
        body.addView(lastCard, UiKit.matchWrapTop(this, 12));
        LinearLayout lastHeader = new LinearLayout(this);
        lastHeader.setOrientation(LinearLayout.HORIZONTAL);
        lastHeader.setGravity(Gravity.CENTER_VERTICAL);
        lastHeader.addView(UiKit.label(this, "Última licença online", 12.5f,
                UiKit.TEXT_PRIMARY, true), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        lastHeader.addView(UiKit.accentBadge(this, "ONLINE"));
        lastCard.addView(lastHeader, UiKit.matchWrap());

        onlineLastStatusTv = UiKit.label(this, "", 10.5f,
                UiKit.TEXT_SECONDARY, false);
        lastCard.addView(onlineLastStatusTv, UiKit.matchWrapTop(this, 4));
        onlineLastKeyTv = new TextView(this);
        onlineLastKeyTv.setTextColor(UiKit.TEXT_PRIMARY);
        onlineLastKeyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        onlineLastKeyTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        onlineLastKeyTv.setTextIsSelectable(true);
        onlineLastKeyTv.setGravity(Gravity.CENTER);
        onlineLastKeyTv.setBackground(UiKit.box(this, UiKit.BG_INPUT,
                UiKit.BORDER_STRONG, 1, 12));
        onlineLastKeyTv.setPadding(UiKit.dp(this, 9), UiKit.dp(this, 10),
                UiKit.dp(this, 9), UiKit.dp(this, 10));
        lastCard.addView(onlineLastKeyTv, UiKit.matchWrapTop(this, 8));

        onlineLastActions = new LinearLayout(this);
        onlineLastActions.setOrientation(LinearLayout.HORIZONTAL);
        Button copyOnline = UiKit.secondaryButton(this, "Copiar", 38);
        copyOnline.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (onlineLastKeyTv != null) copyKey(onlineLastKeyTv.getText().toString());
            }
        });
        Button shareOnline = UiKit.primaryButton(this, "WhatsApp", 38);
        shareOnline.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (lastOnlineLicenseKey != null && OnlineLicensePlans.isSupported(lastOnlinePlanCode)) {
                    shareOnlineLicense(lastOnlineLicenseKey,
                            OnlineLicensePlans.labelForCode(lastOnlinePlanCode));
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
        rb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        rb.setButtonTintList(new ColorStateList(
                new int[][] {new int[] {android.R.attr.state_checked}, new int[] {}},
                new int[] {UiKit.ACCENT, UiKit.TEXT_MUTED}));
        rb.setBackground(UiKit.radioBackground(this));
        rb.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 7),
                UiKit.dp(this, 10), UiKit.dp(this, 7));
        return rb;
    }

    // =========================================================================
    // ABA GERAR
    // =========================================================================

    private ScrollView buildGenerateView() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int padding = UiKit.dp(this, 16);
        body.setPadding(padding, UiKit.dp(this, 10), padding, UiKit.dp(this, 16));
        scroll.addView(body, UiKit.matchWrap());

        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeRow.setGravity(Gravity.CENTER_VERTICAL);
        modeRow.addView(UiKit.activePill(this, "Offline"));
        TextView onlineMode = UiKit.pill(this, "Online", UiKit.BG_INPUT,
                UiKit.BORDER, UiKit.TEXT_SECONDARY);
        onlineMode.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { selectTab(TAB_ONLINE); }
        });
        LinearLayout.LayoutParams modeParams = UiKit.matchWrap();
        modeParams.leftMargin = UiKit.dp(this, 6);
        modeRow.addView(onlineMode, modeParams);
        TextView batchMode = UiKit.pill(this, "Lote", UiKit.BG_INPUT,
                UiKit.BORDER, UiKit.TEXT_SECONDARY);
        batchMode.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { openBatchPicker(); }
        });
        LinearLayout.LayoutParams batchParams = UiKit.matchWrap();
        batchParams.leftMargin = UiKit.dp(this, 6);
        modeRow.addView(batchMode, batchParams);
        body.addView(modeRow, UiKit.matchWrap());

        LinearLayout statsCard = UiKit.glowCard(this, 15);
        body.addView(statsCard, UiKit.matchWrapTop(this, 11));

        LinearLayout remainingHeader = new LinearLayout(this);
        remainingHeader.setOrientation(LinearLayout.HORIZONTAL);
        remainingHeader.setGravity(Gravity.CENTER_VERTICAL);
        remainingHeader.addView(UiKit.label(this, "Chaves restantes", 11f,
                UiKit.TEXT_SECONDARY, false), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nextPillTv = UiKit.activePill(this, "Próxima: #2000 ↓");
        remainingHeader.addView(nextPillTv);
        statsCard.addView(remainingHeader, UiKit.matchWrap());

        statRemainTv = UiKit.label(this, "0", 30f, UiKit.TEXT_PRIMARY, true);
        statRemainTv.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        statsCard.addView(statRemainTv, UiKit.matchWrapTop(this, 5));

        FrameLayout progressTrack = new FrameLayout(this);
        progressTrack.setBackground(UiKit.box(this, UiKit.ACCENT_DEEP, 0, 0, 99));
        LinearLayout.LayoutParams trackParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 6));
        trackParams.topMargin = UiKit.dp(this, 10);
        statsCard.addView(progressTrack, trackParams);

        progressFill = new View(this);
        progressFill.setBackground(UiKit.gradientBox(this,
                new int[] {UiKit.ACCENT_DARK, UiKit.ACCENT}, 0, 0, 99));
        progressTrack.addView(progressFill, new FrameLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout metrics = new LinearLayout(this);
        metrics.setOrientation(LinearLayout.HORIZONTAL);
        statsCard.addView(metrics, UiKit.matchWrapTop(this, 10));
        statTotalTv = addKpi(metrics, "Total");
        LinearLayout.LayoutParams metricGap = UiKit.matchWrap();
        metricGap.width = UiKit.dp(this, 6);
        metrics.addView(new View(this), metricGap);
        statIssuedTv = addKpi(metrics, "Emitidas");
        LinearLayout.LayoutParams secondGap = UiKit.matchWrap();
        secondGap.width = UiKit.dp(this, 6);
        metrics.addView(new View(this), secondGap);

        LinearLayout orderMetric = new LinearLayout(this);
        orderMetric.setOrientation(LinearLayout.VERTICAL);
        orderMetric.setGravity(Gravity.CENTER);
        orderMetric.setBackground(UiKit.box(this, UiKit.BG_INPUT, UiKit.BORDER, 1, 12));
        orderMetric.setPadding(UiKit.dp(this, 7), UiKit.dp(this, 7),
                UiKit.dp(this, 7), UiKit.dp(this, 7));
        orderMetric.addView(UiKit.label(this, "Ordem", 9.5f, UiKit.TEXT_MUTED, false));
        orderPillTv = UiKit.label(this, "#2000 ↓", 11.5f, UiKit.TEXT_PRIMARY, true);
        orderPillTv.setGravity(Gravity.CENTER);
        orderMetric.addView(orderPillTv, UiKit.matchWrapTop(this, 2));
        metrics.addView(orderMetric, UiKit.weightWrap(1f));

        verifiedPillTv = UiKit.accentBadge(this, "Lote importado");
        LinearLayout.LayoutParams verifiedParams = UiKit.matchWrapTop(this, 9);
        statsCard.addView(verifiedPillTv, verifiedParams);

        LinearLayout issueCard = UiKit.card(this, 14);
        body.addView(issueCard, UiKit.matchWrapTop(this, 11));
        LinearLayout issueHeading = new LinearLayout(this);
        issueHeading.setOrientation(LinearLayout.HORIZONTAL);
        issueHeading.setGravity(Gravity.CENTER_VERTICAL);
        issueHeading.addView(UiKit.label(this, "Gerar chave offline", 12.5f,
                UiKit.TEXT_PRIMARY, true), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        issueHeading.addView(UiKit.accentBadge(this, "WAS1"));
        issueCard.addView(issueHeading, UiKit.matchWrap());

        noteInput = UiKit.input(this, "Cliente / observação (ex.: Pix)");
        noteInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        issueCard.addView(noteInput, UiKit.matchWrapTop(this, 9));

        generateBtn = UiKit.primaryButton(this, "Gerar próxima chave", 48);
        generateBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { onGenerateClick(); }
        });
        issueCard.addView(generateBtn, UiKit.matchWrapTop(this, 9));

        resultCard = UiKit.glowCard(this, 13);
        resultCard.setVisibility(View.GONE);
        body.addView(resultCard, UiKit.matchWrapTop(this, 11));

        LinearLayout resultHeader = new LinearLayout(this);
        resultHeader.setOrientation(LinearLayout.HORIZONTAL);
        resultHeader.setGravity(Gravity.CENTER_VERTICAL);
        resultMetaTv = UiKit.label(this, "", 9.5f, UiKit.ACCENT, true);
        resultMetaTv.setSingleLine(true);
        resultMetaTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        resultHeader.addView(resultMetaTv, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        resultHeader.addView(UiKit.successBadge(this, "Emitida"));
        resultCard.addView(resultHeader, UiKit.matchWrap());

        resultNoteTv = UiKit.label(this, "", 12f, UiKit.TEXT_SECONDARY, false);
        resultCard.addView(resultNoteTv, UiKit.matchWrapTop(this, 3));

        resultKeyTv = new TextView(this);
        resultKeyTv.setTextColor(UiKit.TEXT_PRIMARY);
        resultKeyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        resultKeyTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        resultKeyTv.setBackground(UiKit.box(this, UiKit.BG_INPUT,
                UiKit.BORDER_STRONG, 1, 13));
        resultKeyTv.setPadding(UiKit.dp(this, 11), UiKit.dp(this, 12),
                UiKit.dp(this, 11), UiKit.dp(this, 12));
        resultKeyTv.setGravity(Gravity.CENTER);
        resultKeyTv.setTextIsSelectable(true);
        resultKeyTv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                String key = resultKeyTv.getText().toString();
                if (!key.isEmpty()) copyKey(key);
            }
        });
        resultCard.addView(resultKeyTv, UiKit.matchWrapTop(this, 8));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        resultCard.addView(actions, UiKit.matchWrapTop(this, 9));
        Button copyButton = UiKit.secondaryButton(this, "Copiar chave", 38);
        copyButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                String key = resultKeyTv.getText().toString();
                if (!key.isEmpty()) copyKey(key);
            }
        });
        Button whatsappButton = UiKit.primaryButton(this, "WhatsApp", 38);
        whatsappButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                String key = resultKeyTv.getText().toString();
                if (!key.isEmpty()) shareWhatsApp(key);
            }
        });
        actions.addView(copyButton, UiKit.weightWrap(1f));
        actions.addView(UiKit.spacer(this, 8, 1));
        actions.addView(whatsappButton, UiKit.weightWrap(1f));

        LinearLayout chartCard = UiKit.card(this, 13);
        body.addView(chartCard, UiKit.matchWrapTop(this, 11));
        LinearLayout chartTitle = new LinearLayout(this);
        chartTitle.setOrientation(LinearLayout.HORIZONTAL);
        chartTitle.setGravity(Gravity.CENTER_VERTICAL);
        chartTitle.addView(UiKit.label(this, "Emissões", 12.5f,
                UiKit.TEXT_PRIMARY, true), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        chartTitle.addView(UiKit.accentBadge(this, "WAS1"));
        chartCard.addView(chartTitle, UiKit.matchWrap());

        LinearLayout chartRanges = new LinearLayout(this);
        chartRanges.setOrientation(LinearLayout.HORIZONTAL);
        String[] rangeLabels = {"7D", "1M", "6M", "1A"};
        for (int i = 0; i < rangeLabels.length; i++) {
            final int rangeIndex = i;
            TextView rangeButton = UiKit.label(this, rangeLabels[i], 9.5f,
                    UiKit.TEXT_MUTED, true);
            rangeButton.setGravity(Gravity.CENTER);
            rangeButton.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 5),
                    UiKit.dp(this, 8), UiKit.dp(this, 5));
            rangeButton.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { setChartRange(rangeIndex); }
            });
            chartRangeButtons[i] = rangeButton;
            LinearLayout.LayoutParams rangeParams = new LinearLayout.LayoutParams(
                    0, UiKit.dp(this, 28), 1f);
            if (i > 0) rangeParams.leftMargin = UiKit.dp(this, 5);
            chartRanges.addView(rangeButton, rangeParams);
        }
        chartCard.addView(chartRanges, UiKit.matchWrapTop(this, 8));

        issuedChartView = new IssuedChartView(this);
        chartCard.addView(issuedChartView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 104)));
        setChartRange(chartRange);

        LinearLayout onlineCard = UiKit.featureCard(this, 13);
        body.addView(onlineCard, UiKit.matchWrapTop(this, 11));
        onlineCard.addView(UiKit.label(this, "Licenças Online via Supabase", 12f,
                UiKit.TEXT_PRIMARY, true));
        onlineCard.addView(UiKit.label(this,
                "Teste, 1m, 3m, 6m ou 12m por HTTPS. O token não é salvo no aparelho.",
                10.5f, UiKit.TEXT_SECONDARY, false), UiKit.matchWrapTop(this, 4));
        Button onlineButton = UiKit.primaryButton(this, "Emitir licença online", 38);
        onlineButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { selectTab(TAB_ONLINE); }
        });
        onlineCard.addView(onlineButton, UiKit.matchWrapTop(this, 8));

        return scroll;
    }

    private TextView addKpi(LinearLayout row, String title) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(UiKit.box(this, UiKit.BG_INPUT, UiKit.BORDER, 1, 12));
        tile.setPadding(UiKit.dp(this, 5), UiKit.dp(this, 7),
                UiKit.dp(this, 5), UiKit.dp(this, 7));
        TextView value = UiKit.label(this, "0", 13f, UiKit.TEXT_PRIMARY, true);
        value.setGravity(Gravity.CENTER);
        TextView caption = UiKit.label(this, title, 9.5f, UiKit.TEXT_MUTED, false);
        caption.setGravity(Gravity.CENTER);
        tile.addView(value);
        tile.addView(caption, UiKit.matchWrapTop(this, 2));
        row.addView(tile, UiKit.weightWrap(1f));
        return value;
    }

    private void setChartRange(int range) {
        chartRange = Math.max(0, Math.min(3, range));
        for (int i = 0; i < chartRangeButtons.length; i++) {
            boolean selected = i == chartRange;
            TextView button = chartRangeButtons[i];
            if (button == null) continue;
            button.setTextColor(selected ? UiKit.TEXT_PRIMARY : UiKit.TEXT_MUTED);
            button.setBackground(selected
                    ? UiKit.navSelectedBackground(this)
                    : UiKit.rippleBox(this, UiKit.BG_INPUT, UiKit.BORDER, 1, 99, false));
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
        private final Paint pointHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int[] values = new int[7];

        IssuedChartView(Context context) {
            super(context);
            gridPaint.setColor(Color.parseColor("#292b2b"));
            gridPaint.setStyle(Paint.Style.STROKE);
            gridPaint.setStrokeWidth(UiKit.dp(MainActivity.this, 1));
            areaPaint.setStyle(Paint.Style.FILL);
            linePaint.setColor(UiKit.ACCENT);
            linePaint.setStyle(Paint.Style.STROKE);
            linePaint.setStrokeWidth(UiKit.dp(MainActivity.this, 2));
            linePaint.setStrokeCap(Paint.Cap.ROUND);
            linePaint.setStrokeJoin(Paint.Join.ROUND);
            pointPaint.setColor(UiKit.ACCENT);
            pointPaint.setStyle(Paint.Style.FILL);
            pointHaloPaint.setColor(Color.parseColor("#45c8caca"));
            pointHaloPaint.setStyle(Paint.Style.FILL);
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
            if (right <= left || bottom <= top || values.length == 0) return;

            float middle = (top + bottom) / 2f;
            canvas.drawLine(left, top, right, top, gridPaint);
            canvas.drawLine(left, middle, right, middle, gridPaint);
            canvas.drawLine(left, bottom, right, bottom, gridPaint);

            int max = 1;
            for (int value : values) max = Math.max(max, value);
            float step = (right - left) / Math.max(1, values.length - 1);
            float[] xs = new float[values.length];
            float[] ys = new float[values.length];
            for (int i = 0; i < values.length; i++) {
                xs[i] = left + step * i;
                ys[i] = bottom - ((bottom - top) * values[i] / (float) max);
            }

            Path line = new Path();
            Path area = new Path();
            line.moveTo(xs[0], ys[0]);
            area.moveTo(xs[0], bottom);
            area.lineTo(xs[0], ys[0]);
            for (int i = 0; i < values.length - 1; i++) {
                float controlX = (xs[i] + xs[i + 1]) / 2f;
                line.cubicTo(controlX, ys[i], controlX, ys[i + 1], xs[i + 1], ys[i + 1]);
                area.cubicTo(controlX, ys[i], controlX, ys[i + 1], xs[i + 1], ys[i + 1]);
            }
            area.lineTo(xs[xs.length - 1], bottom);
            area.close();
            areaPaint.setShader(new LinearGradient(0f, top, 0f, bottom,
                    new int[] {0x5cc0c2c2, 0x1f7a7c7c, 0x007a7c7c},
                    new float[] {0f, 0.65f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawPath(area, areaPaint);
            canvas.drawPath(line, linePaint);

            float halo = UiKit.dp(MainActivity.this, 8);
            float radius = UiKit.dp(MainActivity.this, 3);
            for (int i = 0; i < values.length; i++) {
                canvas.drawCircle(xs[i], ys[i], halo, pointHaloPaint);
                canvas.drawCircle(xs[i], ys[i], radius, pointPaint);
            }
        }
    }

    private void refreshGenerate() {
        int total = vault.totalCount();
        int issued = vault.issuedCount();
        int remain = vault.remainingCount();
        java.text.NumberFormat ptBr = java.text.NumberFormat.getIntegerInstance(new Locale("pt", "BR"));
        statIssuedTv.setText(ptBr.format(issued));
        statRemainTv.setText(ptBr.format(remain));
        statTotalTv.setText(ptBr.format(total));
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

        orderPillTv.setText(vault.describeOrderShort());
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

        boolean officialBatch = vault.officialVerified;
        verifiedPillTv.setText(officialBatch ? "SHA-256 verificado" : "Lote importado");
        verifiedPillTv.setTextColor(officialBatch ? UiKit.SUCCESS : UiKit.ACCENT);
        verifiedPillTv.setBackground(UiKit.box(this,
                officialBatch ? UiKit.SUCCESS_BG : Color.parseColor("#2e909292"),
                officialBatch ? UiKit.SUCCESS_BORDER : Color.parseColor("#56c8caca"),
                1, 99));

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

        col.addView(UiKit.label(this, "Histórico", 18f, UiKit.TEXT_PRIMARY, true));
        col.addView(UiKit.label(this, "Busca, emissões e ações rápidas", 10.5f,
                UiKit.TEXT_SECONDARY, false), UiKit.matchWrapTop(this, 3));
        historySearchEt = UiKit.input(this, "Buscar por cliente, #número ou chave...");
        historySearchEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refreshHistory(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        col.addView(historySearchEt, UiKit.matchWrap());

        historyCountTv = UiKit.accentBadge(this, "0 emitidas");
        col.addView(historyCountTv, UiKit.matchWrapTop(this, 8));

        historyEmptyTv = UiKit.label(this, "Nenhuma chave emitida ainda.", 13.5f, UiKit.TEXT_MUTED, false);
        historyEmptyTv.setGravity(Gravity.CENTER);
        historyEmptyTv.setPadding(0, UiKit.dp(this, 40), 0, 0);
        historyEmptyTv.setVisibility(View.GONE);
        col.addView(historyEmptyTv, UiKit.matchWrap());

        historyListView = new ListView(this);
        historyListView.setBackgroundColor(Color.TRANSPARENT);
        historyListView.setCacheColorHint(Color.TRANSPARENT);
        historyListView.setDivider(new ColorDrawable(Color.TRANSPARENT));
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

            LinearLayout card = UiKit.card(MainActivity.this, 11);
            LinearLayout content = new LinearLayout(MainActivity.this);
            content.setOrientation(LinearLayout.HORIZONTAL);
            content.setGravity(Gravity.CENTER_VERTICAL);

            FrameLayout iconBox = new FrameLayout(MainActivity.this);
            iconBox.setBackground(UiKit.box(MainActivity.this, UiKit.BG_ELEVATED,
                    UiKit.BORDER_STRONG, 1, 12));
            ImageView keyIcon = new ImageView(MainActivity.this);
            keyIcon.setImageResource(R.drawable.ic_key);
            keyIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iconBox.addView(keyIcon, new FrameLayout.LayoutParams(
                    UiKit.dp(MainActivity.this, 19), UiKit.dp(MainActivity.this, 19),
                    Gravity.CENTER));
            content.addView(iconBox, new LinearLayout.LayoutParams(
                    UiKit.dp(MainActivity.this, 36), UiKit.dp(MainActivity.this, 36)));
            content.addView(UiKit.spacer(MainActivity.this, 9, 1));

            LinearLayout details = new LinearLayout(MainActivity.this);
            details.setOrientation(LinearLayout.VERTICAL);
            TextView noteTv = UiKit.label(MainActivity.this,
                    entry.note.isEmpty() ? "Sem observação" : entry.note,
                    11.5f, entry.note.isEmpty() ? UiKit.TEXT_MUTED : UiKit.TEXT_PRIMARY,
                    !entry.note.isEmpty());
            noteTv.setSingleLine(true);
            noteTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            details.addView(noteTv);

            TextView keyTv = new TextView(MainActivity.this);
            keyTv.setText(key);
            keyTv.setTextColor(UiKit.TEXT_MUTED);
            keyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            keyTv.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
            keyTv.setSingleLine(true);
            keyTv.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            details.addView(keyTv, UiKit.matchWrapTop(MainActivity.this, 3));
            content.addView(details, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout meta = new LinearLayout(MainActivity.this);
            meta.setOrientation(LinearLayout.VERTICAL);
            meta.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
            TextView number = UiKit.label(MainActivity.this, "#" + (entry.index + 1),
                    11f, UiKit.ACCENT, true);
            number.setGravity(Gravity.RIGHT);
            TextView date = UiKit.label(MainActivity.this,
                    entry.issuedAtMs > 0 ? dateFmt.format(new Date(entry.issuedAtMs)) : "—",
                    8.5f, UiKit.TEXT_MUTED, false);
            date.setGravity(Gravity.RIGHT);
            meta.addView(number);
            meta.addView(date, UiKit.matchWrapTop(MainActivity.this, 2));
            content.addView(meta, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            card.addView(content, UiKit.matchWrap());

            LinearLayout actions = new LinearLayout(MainActivity.this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            Button copy = UiKit.secondaryButton(MainActivity.this, "Copiar", 32);
            copy.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            copy.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { copyKey(key); }
            });
            Button whatsapp = UiKit.secondaryButton(MainActivity.this, "WhatsApp", 32);
            whatsapp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            whatsapp.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { shareWhatsApp(key); }
            });
            Button options = UiKit.secondaryButton(MainActivity.this, "Opções", 32);
            options.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            options.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { showHistoryOptions(entry); }
            });
            actions.addView(copy, UiKit.weightWrap(1f));
            actions.addView(UiKit.spacer(MainActivity.this, 6, 1));
            actions.addView(whatsapp, UiKit.weightWrap(1f));
            actions.addView(UiKit.spacer(MainActivity.this, 6, 1));
            actions.addView(options, UiKit.weightWrap(1f));
            card.addView(actions, UiKit.matchWrapTop(MainActivity.this, 8));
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
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int padding = UiKit.dp(this, 16);
        body.setPadding(padding, UiKit.dp(this, 12), padding, UiKit.dp(this, 16));
        scroll.addView(body, UiKit.matchWrap());

        body.addView(UiKit.label(this, "Ajustes", 18f, UiKit.TEXT_PRIMARY, true));
        body.addView(UiKit.label(this,
                "Ordem, backup, segurança e preferências", 10.5f,
                UiKit.TEXT_SECONDARY, false), UiKit.matchWrapTop(this, 3));

        LinearLayout orderCard = UiKit.card(this, 13);
        body.addView(orderCard, UiKit.matchWrapTop(this, 12));
        orderCard.addView(UiKit.label(this, "Ordem de emissão & PC", 12.5f,
                UiKit.TEXT_PRIMARY, true));
        settingsOrderSummaryTv = UiKit.label(this, "", 10f,
                UiKit.ACCENT, false);
        settingsOrderSummaryTv.setLineSpacing(UiKit.dp(this, 1), 1f);
        orderCard.addView(settingsOrderSummaryTv, UiKit.matchWrapTop(this, 3));
        orderCard.addView(settingsActionRow("Alterar ordem / número inicial",
                "Escolha sequência e ponto de partida", false, new View.OnClickListener() {
                    @Override public void onClick(View view) { showOrderDialog(); }
                }), UiKit.matchWrapTop(this, 9));
        orderCard.addView(settingsActionRow("Marcar faixa como emitida",
                "Registre as chaves já usadas no PC", false, new View.OnClickListener() {
                    @Override public void onClick(View view) { showMarkRangeDialog(); }
                }), UiKit.matchWrapTop(this, 7));
        orderCard.addView(settingsActionRow("Marcar chave específica",
                "Cole uma chave WAS1 já enviada", false, new View.OnClickListener() {
                    @Override public void onClick(View view) { showMarkKeyDialog(); }
                }), UiKit.matchWrapTop(this, 7));

        LinearLayout backupCard = UiKit.card(this, 13);
        body.addView(backupCard, UiKit.matchWrapTop(this, 11));
        LinearLayout backupHeader = new LinearLayout(this);
        backupHeader.setOrientation(LinearLayout.HORIZONTAL);
        backupHeader.setGravity(Gravity.CENTER_VERTICAL);
        backupHeader.addView(UiKit.label(this, "Backup de emitidas", 12.5f,
                UiKit.TEXT_PRIMARY, true), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        backupHeader.addView(UiKit.accentBadge(this, "JSON · TXT"));
        backupCard.addView(backupHeader, UiKit.matchWrap());
        backupCard.addView(UiKit.label(this,
                "Somente as chaves emitidas são exportadas; chaves livres não saem do cofre.",
                9.5f, UiKit.TEXT_MUTED, false), UiKit.matchWrapTop(this, 3));
        settingsBatchInfoTv = UiKit.label(this, "", 9.5f,
                UiKit.TEXT_SECONDARY, false);
        settingsBatchInfoTv.setLineSpacing(UiKit.dp(this, 1), 1f);
        backupCard.addView(settingsBatchInfoTv, UiKit.matchWrapTop(this, 7));
        backupCard.addView(settingsActionRow("Reimportar / trocar lote",
                "Keygen.exe / .zip / .txt", false, new View.OnClickListener() {
                    @Override public void onClick(View view) { openBatchPicker(); }
                }), UiKit.matchWrapTop(this, 8));
        backupCard.addView(settingsActionRow("Importar backup (.json ou .txt)",
                "Mescle dados de chaves já emitidas", false, new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        suppressNextAutoLock = true;
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("*/*");
                        startActivityForResult(intent, REQ_IMPORT_BACKUP);
                    }
                }), UiKit.matchWrapTop(this, 7));
        backupCard.addView(settingsActionRow("Exportar backup (.json)",
                "Dados estruturados das chaves emitidas", false, new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        createExportFile("was-keygen-backup.json", "application/json", REQ_EXPORT_JSON);
                    }
                }), UiKit.matchWrapTop(this, 7));
        backupCard.addView(settingsActionRow("Exportar lista legível (.txt)",
                "Data, número e observações", false, new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        createExportFile("was-keygen-emitidas.txt", "text/plain", REQ_EXPORT_TXT);
                    }
                }), UiKit.matchWrapTop(this, 7));

        LinearLayout securityCard = UiKit.card(this, 13);
        body.addView(securityCard, UiKit.matchWrapTop(this, 11));
        securityCard.addView(UiKit.label(this, "Segurança", 12.5f,
                UiKit.TEXT_PRIMARY, true));
        securityCard.addView(settingsActionRow("Alterar PIN de acesso",
                "Use de 4 a 6 dígitos", false, new View.OnClickListener() {
                    @Override public void onClick(View view) { showChangePinDialog(); }
                }), UiKit.matchWrapTop(this, 8));

        secureCheck = new Switch(this);
        secureCheck.setShowText(false);
        secureCheck.setPadding(0, 0, 0, 0);
        secureCheck.setContentDescription("Bloquear capturas de tela");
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
        securityCard.addView(settingsToggleRow("Bloquear capturas (FLAG_SECURE)",
                "Recomendado", secureCheck), UiKit.matchWrapTop(this, 8));

        waTplCheck = new Switch(this);
        waTplCheck.setShowText(false);
        waTplCheck.setPadding(0, 0, 0, 0);
        waTplCheck.setContentDescription("Mensagem pronta no WhatsApp");
        waTplCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (vault.whatsappTemplate != isChecked) {
                    vault.whatsappTemplate = isChecked;
                    persistVault();
                }
            }
        });
        securityCard.addView(settingsToggleRow("Mensagem pronta no WhatsApp",
                "Incluir instruções ao compartilhar", waTplCheck), UiKit.matchWrapTop(this, 4));

        body.addView(settingsActionRow("Apagar lote e histórico",
                "Ação irreversível; uma confirmação será solicitada", true,
                new View.OnClickListener() {
                    @Override public void onClick(View view) { confirmWipe(); }
                }), UiKit.matchWrapTop(this, 12));

        TextView version = UiKit.label(this,
                "WAS Keygen v1.2.1  •  online + offline  •  sem token embutido",
                9.5f, UiKit.TEXT_MUTED, false);
        version.setGravity(Gravity.CENTER);
        body.addView(version, UiKit.matchWrapTop(this, 12));
        return scroll;
    }

    private LinearLayout settingsActionRow(String title, String subtitle, boolean danger,
            View.OnClickListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(UiKit.rippleBox(this,
                danger ? UiKit.DANGER_BG : UiKit.BG_INPUT,
                danger ? UiKit.DANGER_BORDER : UiKit.BORDER,
                1, 12, false));
        row.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 8),
                UiKit.dp(this, 8), UiKit.dp(this, 8));
        row.setMinimumHeight(UiKit.dp(this, 48));

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = UiKit.label(this, title, 10.5f,
                danger ? UiKit.DANGER_TEXT : UiKit.TEXT_PRIMARY, true);
        labels.addView(titleView);
        TextView subtitleView = UiKit.label(this, subtitle, 9f,
                UiKit.TEXT_MUTED, false);
        labels.addView(subtitleView, UiKit.matchWrapTop(this, 2));
        row.addView(labels, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView arrow = UiKit.label(this, "›", 20f,
                danger ? UiKit.DANGER_TEXT : UiKit.TEXT_MUTED, false);
        arrow.setGravity(Gravity.CENTER);
        row.addView(arrow, new LinearLayout.LayoutParams(
                UiKit.dp(this, 20), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setContentDescription(title + ". " + subtitle);
        row.setOnClickListener(listener);
        return row;
    }

    private LinearLayout settingsToggleRow(String title, String subtitle, Switch toggle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(UiKit.dp(this, 3), UiKit.dp(this, 5),
                UiKit.dp(this, 3), UiKit.dp(this, 5));

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(UiKit.label(this, title, 10.5f,
                UiKit.TEXT_PRIMARY, true));
        labels.addView(UiKit.label(this, subtitle, 9f,
                UiKit.TEXT_MUTED, false), UiKit.matchWrapTop(this, 2));
        row.addView(labels, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(toggle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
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
