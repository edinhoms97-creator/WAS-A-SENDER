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
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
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
    private static final String PIN_BACKSPACE = "backspace";

    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US);
    private final SimpleDateFormat shortDateFmt = new SimpleDateFormat("dd/MM", Locale.US);

    private VaultStorage storage;
    private VaultModel vault = new VaultModel();
    private PinStore.PinRecord pinRecord;
    private AlertDialog onlineLicenseDialog;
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
    private ScrollView lockView;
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
    private TextView onlineLastBadgeTv;
    private TextView onlineLastKeyTv;
    private LinearLayout onlineLastActions;
    private final LinearLayout[] onlinePlanRows = new LinearLayout[5];
    private final TextView[] onlinePlanBadges = new TextView[5];
    private final TextView[] onlinePlanCodes = new TextView[5];
    private Button onlineAuthorizeButton;
    private int selectedOnlinePlan = 1;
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
    private TextView resultIssuedBadgeTv;
    private TextView resultNoteTv;
    private TextView resultKeyTv;
    private LinearLayout resultActions;
    private final Button[] resultActionButtons = new Button[3];
    private Button shareResultButton;
    private IssuedChartView issuedChartView;
    private TextView chartInfoLabelTv;
    private TextView chartInfoValueTv;
    private TextView chartTrendTv;
    private TextView chartHintTv;
    private LinearLayout chartLabelsRow;
    private final List<TextView> chartLabelViews = new ArrayList<TextView>();
    private final TextView[] chartRangeButtons = new TextView[4];
    private ChartData chartData;
    private int chartSelectedIndex = 0;
    private int chartRange = 2;

    // Aba Historico
    private LinearLayout historyView;
    private EditText historySearchEt;
    private TextView historyCountTv;
    private TextView historySummaryTv;
    private TextView historyEmptyTv;
    private ListView historyListView;
    private final TextView[] historyFilterButtons = new TextView[4];
    private int historyFilter = 0;
    private final List<VaultModel.IssuedEntry> filteredHistory = new ArrayList<VaultModel.IssuedEntry>();
    private HistoryAdapter historyAdapter;

    // Aba Ajustes
    private ScrollView settingsView;
    private TextView settingsBatchInfoTv;
    private TextView settingsOrderSummaryTv;
    private ToggleControl secureCheck;
    private ToggleControl waTplCheck;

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

    private ScrollView buildLockView() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setBackground(UiKit.screenBackground(this));

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(Color.TRANSPARENT);
        int horizontal = UiKit.dp(this, 20);
        wrap.setPadding(horizontal, UiKit.dp(this, 14), horizontal, UiKit.dp(this, 14));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView badge = UiKit.badgeW(this, 32, 0f, 12f);
        badge.setContentDescription("WAS A SENDER");
        header.addView(badge);
        header.addView(UiKit.spacer(this, 9, 1));

        LinearLayout identity = new LinearLayout(this);
        identity.setOrientation(LinearLayout.VERTICAL);
        TextView brand = UiKit.label(this, "WAS Keygen", 14f, UiKit.TEXT_PRIMARY, true);
        brand.setSingleLine(true);
        brand.setEllipsize(android.text.TextUtils.TruncateAt.END);
        identity.addView(brand);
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
        lockBadge.setBackground(UiKit.radialGlowCircle(this));
        ImageView lockIcon = new ImageView(this);
        lockIcon.setImageResource(R.drawable.ic_lock);
        lockIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        lockIcon.setColorFilter(UiKit.ACCENT, PorterDuff.Mode.SRC_IN);
        FrameLayout.LayoutParams iconParams = new FrameLayout.LayoutParams(
                UiKit.dp(this, 26), UiKit.dp(this, 26), Gravity.CENTER);
        lockBadge.addView(lockIcon, iconParams);
        center.addView(lockBadge, new LinearLayout.LayoutParams(
                UiKit.dp(this, 56), UiKit.dp(this, 56)));

        TextView prompt = UiKit.label(this, "Digite o PIN de acesso", 18f, UiKit.TEXT_PRIMARY, true);
        prompt.setGravity(Gravity.CENTER);
        prompt.setMaxLines(2);
        prompt.setEllipsize(android.text.TextUtils.TruncateAt.END);
        center.addView(prompt, UiKit.matchWrapTop(this, 13));

        TextView security = UiKit.label(this, "Protegido por PBKDF2-HMAC-SHA256", 11f,
                UiKit.TEXT_SECONDARY, false);
        security.setGravity(Gravity.CENTER);
        security.setSingleLine(true);
        security.setEllipsize(android.text.TextUtils.TruncateAt.END);
        center.addView(security, UiKit.matchWrapTop(this, 3));

        dotsRow = new LinearLayout(this);
        dotsRow.setOrientation(LinearLayout.HORIZONTAL);
        dotsRow.setGravity(Gravity.CENTER);
        center.addView(dotsRow, UiKit.matchWrapTop(this, 18));

        lockStatusTv = UiKit.label(this, " ", 11f, UiKit.TEXT_MUTED, false);
        lockStatusTv.setGravity(Gravity.CENTER);
        lockStatusTv.setMaxLines(2);
        lockStatusTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        center.addView(lockStatusTv, UiKit.matchWrapTop(this, 5));
        wrap.addView(center, UiKit.matchWrap());

        wrap.addView(new View(this), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        String[][] rows = new String[][] {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"", "0", PIN_BACKSPACE}
        };
        LinearLayout padBox = new LinearLayout(this);
        padBox.setOrientation(LinearLayout.VERTICAL);
        padBox.setClipChildren(false);
        final int keyGap = UiKit.dp(this, 14);
        final int initialKeySize = pinKeyDiameterPx(
                getResources().getDisplayMetrics().widthPixels - 2 * horizontal);
        for (int r = 0; r < rows.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams rowParams = UiKit.matchWrap();
            if (r > 0) rowParams.topMargin = UiKit.dp(this, 10);
            padBox.addView(row, rowParams);

            for (int c = 0; c < 3; c++) {
                final String key = rows[r][c];
                LinearLayout.LayoutParams keyParams = new LinearLayout.LayoutParams(
                        initialKeySize, initialKeySize);
                if (c > 0) keyParams.leftMargin = keyGap;
                if (key.isEmpty()) {
                    row.addView(new View(this), keyParams);
                    continue;
                }
                if (PIN_BACKSPACE.equals(key)) {
                    FrameLayout deleteButton = new FrameLayout(this);
                    deleteButton.setBackground(UiKit.rippleBox(this, UiKit.BG_INPUT,
                            UiKit.BORDER_STRONG, 1, 99, false));
                    deleteButton.setClickable(true);
                    deleteButton.setFocusable(true);
                    deleteButton.setContentDescription("Apagar último dígito");
                    ImageView deleteIcon = new ImageView(this);
                    deleteIcon.setImageResource(R.drawable.ic_backspace);
                    deleteIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    deleteIcon.setColorFilter(UiKit.TEXT_SECONDARY, PorterDuff.Mode.SRC_IN);
                    deleteButton.addView(deleteIcon, new FrameLayout.LayoutParams(
                            UiKit.dp(this, 20), UiKit.dp(this, 20), Gravity.CENTER));
                    deleteButton.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View view) { onPinKey(key); }
                    });
                    row.addView(deleteButton, keyParams);
                    continue;
                }
                Button keyButton = new Button(this);
                keyButton.setText(key);
                keyButton.setAllCaps(false);
                keyButton.setStateListAnimator(null);
                keyButton.setMinWidth(0);
                keyButton.setMinimumWidth(0);
                keyButton.setMinHeight(0);
                keyButton.setMinimumHeight(0);
                keyButton.setPadding(0, 0, 0, 0);
                boolean digit = key.length() == 1 && key.charAt(0) >= '0' && key.charAt(0) <= '9';
                keyButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, digit ? 18f : 15f);
                keyButton.setTextColor(digit ? UiKit.TEXT_PRIMARY : UiKit.TEXT_SECONDARY);
                keyButton.setTypeface(Typeface.DEFAULT, digit ? Typeface.BOLD : Typeface.NORMAL);
                keyButton.setBackground(UiKit.rippleBox(this,
                        digit ? UiKit.BG_CARD : UiKit.BG_INPUT,
                        digit ? UiKit.BORDER : UiKit.BORDER_STRONG,
                        1, 99, false));
                keyButton.setGravity(Gravity.CENTER);
                keyButton.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) { onPinKey(key); }
                });
                row.addView(keyButton, keyParams);
            }
        }
        padBox.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int left, int top, int right, int bottom,
                    int oldLeft, int oldTop, int oldRight, int oldBottom) {
                int diameter = pinKeyDiameterPx(view.getWidth());
                for (int rowIndex = 0; rowIndex < padBox.getChildCount(); rowIndex++) {
                    ViewGroup row = (ViewGroup) padBox.getChildAt(rowIndex);
                    for (int column = 0; column < row.getChildCount(); column++) {
                        View keyView = row.getChildAt(column);
                        LinearLayout.LayoutParams params =
                                (LinearLayout.LayoutParams) keyView.getLayoutParams();
                        int margin = column == 0 ? 0 : keyGap;
                        if (params.width != diameter || params.height != diameter
                                || params.leftMargin != margin) {
                            params.width = diameter;
                            params.height = diameter;
                            params.leftMargin = margin;
                            keyView.setLayoutParams(params);
                        }
                    }
                }
            }
        });
        wrap.addView(padBox, UiKit.matchWrap());

        TextView footer = UiKit.label(this,
                "WAS Keygen v1.2.1  •  online + offline  •  sem token embutido",
                9.5f, UiKit.TEXT_MUTED, false);
        footer.setGravity(Gravity.CENTER);
        footer.setSingleLine(true);
        footer.setEllipsize(android.text.TextUtils.TruncateAt.END);
        wrap.addView(footer, UiKit.matchWrapTop(this, 4));
        scroll.addView(wrap, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private int pinKeyDiameterPx(int availableWidthPx) {
        float density = getResources().getDisplayMetrics().density;
        float availableWidthDp = Math.max(0f, availableWidthPx / density);
        float maxByFitDp = Math.max(1f, (availableWidthDp - 28f) / 3f);
        float targetDiameterDp = Math.min(56f, maxByFitDp);
        return UiKit.dp(this, targetDiameterDp);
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
            lockStatusTv.setTextColor(UiKit.TEXT_SECONDARY);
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
        if (PIN_BACKSPACE.equals(key)) {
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
                                    lockStatusTv.setTextColor(UiKit.TEXT_SECONDARY);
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
        tabBar.setGravity(Gravity.CENTER);
        tabBar.setBackground(UiKit.navContainerBackground(this));
        int navHorizontalPad = UiKit.dp(this, 5);
        tabBar.setPadding(navHorizontalPad, 0, navHorizontalPad, 0);
        int[] tabIcons = new int[] {
                R.drawable.ic_nav_home,
                R.drawable.ic_nav_online,
                R.drawable.ic_nav_history,
                R.drawable.ic_nav_settings
        };
        String[] tabLabels = new String[] {"Início", "Online", "Histórico", "Ajustes"};
        for (int i = 0; i < tabButtons.length; i++) {
            final int index = i;
            boolean selected = i == activeTab;
            Button button = new Button(this);
            button.setText(selected ? tabLabels[i] : "");
            button.setAllCaps(false);
            button.setMaxLines(1);
            button.setEllipsize(android.text.TextUtils.TruncateAt.END);
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setStateListAnimator(null);
            button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            button.setTextColor(selected ? UiKit.TEXT_PRIMARY : UiKit.TEXT_MUTED);
            button.setGravity(Gravity.CENTER);
            button.setIncludeFontPadding(false);
            button.setPadding(UiKit.dp(this, 2), 0, UiKit.dp(this, 2), 0);
            button.setCompoundDrawablePadding(UiKit.dp(this, selected ? 3 : 0));
            Drawable icon = getDrawable(tabIcons[i]).mutate();
            icon.setBounds(0, 0, UiKit.dp(this, 16), UiKit.dp(this, 16));
            icon.setColorFilter(selected ? UiKit.ACCENT : UiKit.TEXT_MUTED, PorterDuff.Mode.SRC_IN);
            button.setCompoundDrawablesRelative(icon, null, null, null);
            button.setBackground(selected
                    ? UiKit.navSelectedBackground(this) : UiKit.navIdleBackground(this));
            button.setContentDescription(tabLabels[i]);
            button.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { selectTab(index); }
            });
            LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(
                    0, UiKit.dp(this, 36), 1f);
            if (i > 0) buttonParams.leftMargin = UiKit.dp(this, 3);
            tabButtons[i] = button;
            tabBar.addView(button, buttonParams);
        }
        LinearLayout.LayoutParams navParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 56));
        navParams.leftMargin = UiKit.dp(this, 12);
        navParams.rightMargin = UiKit.dp(this, 12);
        navParams.topMargin = UiKit.dp(this, 7);
        navParams.bottomMargin = UiKit.dp(this, 10);
        root.addView(tabBar, navParams);
        return root;
    }

    private FrameLayout iconActionButton(int iconRes, String description,
            View.OnClickListener listener) {
        FrameLayout button = new FrameLayout(this);
        button.setBackground(UiKit.rippleBox(this, UiKit.BG_CARD, UiKit.BORDER, 1, 99, false));
        button.setClickable(true);
        button.setFocusable(true);
        button.setContentDescription(description);
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setColorFilter(UiKit.TEXT_SECONDARY, PorterDuff.Mode.SRC_IN);
        button.addView(icon, new FrameLayout.LayoutParams(
                UiKit.dp(this, 16), UiKit.dp(this, 16), Gravity.CENTER));
        button.setOnClickListener(listener);
        return button;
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
            button.setMinimumWidth(0);
            button.setPadding(UiKit.dp(this, 2), 0, UiKit.dp(this, 2), 0);
            button.setBackground(sel
                    ? UiKit.navSelectedBackground(this) : UiKit.navIdleBackground(this));
            button.setCompoundDrawablePadding(sel ? UiKit.dp(this, 3) : 0);
            Drawable icon = button.getCompoundDrawablesRelative()[0];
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
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int padding = UiKit.dp(this, 16);
        body.setPadding(padding, UiKit.dp(this, 10), padding, UiKit.dp(this, 20));
        scroll.addView(body, UiKit.matchWrap());

        LinearLayout importHeader = new LinearLayout(this);
        importHeader.setOrientation(LinearLayout.HORIZONTAL);
        importHeader.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout importTitle = new LinearLayout(this);
        importTitle.setOrientation(LinearLayout.VERTICAL);
        TextView importTitleTv = UiKit.label(this, "Importar Lote", 18f,
                UiKit.TEXT_PRIMARY, true);
        importTitleTv.setSingleLine(true);
        importTitleTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        importTitle.addView(importTitleTv);
        TextView importSubtitleTv = UiKit.label(this, "Offline WAS1 + Online Supabase", 10.5f,
                UiKit.TEXT_SECONDARY, false);
        importSubtitleTv.setSingleLine(true);
        importSubtitleTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        importTitle.addView(importSubtitleTv, UiKit.matchWrapTop(this, 2));
        importHeader.addView(importTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        FrameLayout importLock = iconActionButton(R.drawable.ic_lock, "Bloquear cofre",
                new View.OnClickListener() {
                    @Override public void onClick(View view) { showLocked(); }
                });
        importHeader.addView(importLock, new LinearLayout.LayoutParams(
                UiKit.dp(this, 32), UiKit.dp(this, 32)));
        body.addView(importHeader, UiKit.matchWrap());

        LinearLayout securityCard = UiKit.glowCard(this, 14);
        body.addView(securityCard, UiKit.matchWrapTop(this, 12));
        LinearLayout securityHeader = new LinearLayout(this);
        securityHeader.setOrientation(LinearLayout.HORIZONTAL);
        securityHeader.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout securityIcon = new FrameLayout(this);
        securityIcon.setBackground(UiKit.box(this, Color.parseColor("#2e909292"),
                UiKit.ACCENT_BORDER, 1, 12));
        ImageView shield = new ImageView(this);
        shield.setImageResource(R.drawable.ic_shield);
        shield.setColorFilter(UiKit.ACCENT, PorterDuff.Mode.SRC_IN);
        FrameLayout.LayoutParams shieldParams = new FrameLayout.LayoutParams(
                UiKit.dp(this, 20), UiKit.dp(this, 20), Gravity.CENTER);
        securityIcon.addView(shield, shieldParams);
        securityHeader.addView(securityIcon, new LinearLayout.LayoutParams(
                UiKit.dp(this, 38), UiKit.dp(this, 38)));
        securityHeader.addView(UiKit.spacer(this, 9, 1));
        LinearLayout securityTitle = new LinearLayout(this);
        securityTitle.setOrientation(LinearLayout.VERTICAL);
        TextView securityTitleTv = UiKit.label(this, "Cofre sem chaves embutidas", 11.5f,
                UiKit.TEXT_PRIMARY, true);
        securityTitleTv.setSingleLine(true);
        securityTitleTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        securityTitle.addView(securityTitleTv);
        TextView securitySubtitleTv = UiKit.label(this, "AES-256-GCM local", 10f,
                UiKit.ACCENT, false);
        securitySubtitleTv.setSingleLine(true);
        securitySubtitleTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        securityTitle.addView(securitySubtitleTv, UiKit.matchWrapTop(this, 2));
        securityHeader.addView(securityTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        securityCard.addView(securityHeader, UiKit.matchWrap());
        TextView securityCopy = UiKit.label(this,
                "Selecione seu Keygen.exe, WAS-A-SENDER-MENSAGENS.zip ou .txt com as 2.000 chaves. "
                        + "A verificação SHA-256 aparece quando aplicável; o lote fica protegido neste aparelho.",
                10.5f, UiKit.TEXT_SECONDARY, false);
        securityCopy.setLineSpacing(UiKit.dp(this, 2), 1f);
        securityCopy.setMaxLines(4);
        securityCopy.setEllipsize(android.text.TextUtils.TruncateAt.END);
        securityCard.addView(securityCopy, UiKit.matchWrapTop(this, 8));

        LinearLayout orderCard = UiKit.card(this, 14);
        body.addView(orderCard, UiKit.matchWrapTop(this, 12));
        orderCard.addView(UiKit.label(this, "Ordem inicial de emissão", 12f,
                UiKit.TEXT_PRIMARY, true));

        final String[] optionTitles = {
                "Do #2000 para baixo",
                "Do #1 para cima",
                "Número específico"
        };
        final String[] optionSubtitles = {
                "Recomendado com PC",
                "Mesma ordem do PC",
                "Escolha início (1 a 2000)"
        };
        final String[] optionBadges = {"Padrão", "", ""};
        final LinearLayout[] optionRows = new LinearLayout[3];
        final FrameLayout[] optionIndicators = new FrameLayout[3];
        final int[] selectedOption = {0};

        final LinearLayout customRow = new LinearLayout(this);
        customRow.setOrientation(LinearLayout.HORIZONTAL);
        customRow.setGravity(Gravity.CENTER_VERTICAL);
        customRow.setVisibility(View.GONE);
        final EditText startInput = UiKit.input(this, "Ex.: 1001");
        startInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        startInput.setText("1001");
        startInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        final Button directionButton = UiKit.secondaryButton(this, "Subindo ↑", 36);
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

        for (int i = 0; i < optionRows.length; i++) {
            LinearLayout option = new LinearLayout(this);
            option.setOrientation(LinearLayout.HORIZONTAL);
            option.setGravity(Gravity.CENTER_VERTICAL);
            option.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 8),
                    UiKit.dp(this, 10), UiKit.dp(this, 8));
            FrameLayout indicator = new FrameLayout(this);
            LinearLayout.LayoutParams indicatorParams = new LinearLayout.LayoutParams(
                    UiKit.dp(this, 16), UiKit.dp(this, 16));
            option.addView(indicator, indicatorParams);
            option.addView(UiKit.spacer(this, 9, 1));

            LinearLayout labels = new LinearLayout(this);
            labels.setOrientation(LinearLayout.VERTICAL);
            TextView title = UiKit.label(this, optionTitles[i], 11.5f,
                    UiKit.TEXT_PRIMARY, true);
            title.setSingleLine(true);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            TextView subtitle = UiKit.label(this, optionSubtitles[i], 10f,
                    UiKit.TEXT_MUTED, false);
            subtitle.setSingleLine(true);
            subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
            labels.addView(title);
            labels.addView(subtitle, UiKit.matchWrapTop(this, 1));
            option.addView(labels, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (!optionBadges[i].isEmpty()) {
                TextView badge = UiKit.accentBadge(this, optionBadges[i]);
                option.addView(badge, UiKit.matchWrap());
            }
            optionRows[i] = option;
            optionIndicators[i] = indicator;
            orderCard.addView(option, UiKit.matchWrapTop(this, i == 0 ? 8 : 6));
        }
        updateImportOptionStyles(optionRows, optionIndicators, selectedOption[0]);
        for (int i = 0; i < optionRows.length; i++) {
            final int optionIndex = i;
            optionRows[i].setClickable(true);
            optionRows[i].setFocusable(true);
            optionRows[i].setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    selectedOption[0] = optionIndex;
                    if (optionIndex == 0) {
                        pendingImportMode = VaultModel.MODE_REVERSE;
                    } else if (optionIndex == 1) {
                        pendingImportMode = VaultModel.MODE_FORWARD;
                    } else {
                        pendingImportMode = VaultModel.MODE_CUSTOM_UP;
                        directionButton.setText("Subindo ↑");
                    }
                    customRow.setVisibility(optionIndex == 2 ? View.VISIBLE : View.GONE);
                    updateImportOptionStyles(optionRows, optionIndicators, selectedOption[0]);
                }
            });
        }
        orderCard.addView(customRow, UiKit.matchWrapTop(this, 8));

        Button importButton = UiKit.primaryButton(this, "Selecionar Keygen.exe / .txt / .zip", 40);
        importButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (selectedOption[0] == 2) {
                    int number = parseIntSafe(startInput.getText().toString(), 1001);
                    pendingImportStart = Math.max(1, Math.min(KeyParser.EXPECTED_COUNT, number));
                }
                openBatchPicker();
            }
        });
        body.addView(importButton, UiKit.matchWrapTop(this, 12));

        TextView pinLink = UiKit.label(this, "Alterar PIN de acesso", 10.5f,
                UiKit.TEXT_MUTED, true);
        pinLink.setGravity(Gravity.CENTER);
        pinLink.setPadding(0, UiKit.dp(this, 7), 0, UiKit.dp(this, 5));
        pinLink.setContentDescription("Alterar PIN de acesso");
        pinLink.setClickable(true);
        pinLink.setFocusable(true);
        pinLink.setBackground(UiKit.navIdleBackground(this));
        pinLink.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showChangePinDialog(); }
        });
        body.addView(pinLink, UiKit.matchWrapTop(this, 2));
        body.addView(buildOnlineIssueCard(), UiKit.matchWrapTop(this, 7));
        return scroll;
    }

    private void updateImportOptionStyles(LinearLayout[] rows, FrameLayout[] indicators, int selected) {
        for (int i = 0; i < rows.length; i++) {
            boolean checked = i == selected;
            rows[i].setBackground(UiKit.rippleBox(this,
                    checked ? Color.parseColor("#2e909292") : UiKit.BG_INPUT,
                    checked ? Color.parseColor("#56c8caca") : UiKit.BORDER,
                    1, 12, false));
            indicators[i].removeAllViews();
            indicators[i].setBackground(UiKit.box(this, Color.TRANSPARENT,
                    checked ? UiKit.ACCENT : UiKit.TEXT_MUTED, 1.5f, 99));
            if (checked) {
                View dot = new View(this);
                dot.setBackground(UiKit.box(this, UiKit.ACCENT, 0, 0, 99));
                indicators[i].addView(dot, new FrameLayout.LayoutParams(
                        UiKit.dp(this, 8), UiKit.dp(this, 8), Gravity.CENTER));
            }
        }
    }

    private LinearLayout buildOnlineIssueCard() {
        LinearLayout card = UiKit.featureCard(this, 14);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView title = UiKit.label(this, "Emitir Online sem Lote", 12f,
                UiKit.TEXT_PRIMARY, true);
        title.setGravity(Gravity.CENTER);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(title, UiKit.matchWrap());
        TextView description = UiKit.label(this,
                "Planos Teste (7 dias), 1m, 3m, 6m e 12m direto via Supabase HTTPS.",
                10f, UiKit.TEXT_SECONDARY, false);
        description.setGravity(Gravity.CENTER);
        description.setLineSpacing(UiKit.dp(this, 1), 1f);
        description.setMaxLines(3);
        description.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(description, UiKit.matchWrapTop(this, 8));
        Button issueOnline = UiKit.primaryButton(this, "Escolher plano online", 32);
        issueOnline.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        issueOnline.setPadding(UiKit.dp(this, 16), 0, UiKit.dp(this, 16), 0);
        issueOnline.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showOnlineLicenseDialog(); }
        });
        LinearLayout.LayoutParams buttonParams = UiKit.matchWrapTop(this, 8);
        card.addView(issueOnline, buttonParams);
        card.addView(UiKit.label(this,
                "O token administrativo é solicitado a cada emissão e não é salvo no aparelho.",
                9.5f, UiKit.TEXT_MUTED, false), UiKit.matchWrapTop(this, 6));
        return card;
    }

    private ScrollView buildOnlineView() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setBackgroundColor(Color.TRANSPARENT);
        scroll.setClipToPadding(false);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int padding = UiKit.dp(this, 16);
        body.setPadding(padding, UiKit.dp(this, 8), padding, UiKit.dp(this, 20));
        scroll.addView(body, UiKit.matchWrap());

        body.addView(UiKit.label(this, "Licenças Online", 18f, UiKit.TEXT_PRIMARY, true));
        TextView subtitle = UiKit.label(this,
                "Emissão direta via Supabase HTTPS",
                10.5f, UiKit.TEXT_SECONDARY, false);
        body.addView(subtitle, UiKit.matchWrapTop(this, 2));

        LinearLayout endpointCard = UiKit.glowCard(this, 12);
        body.addView(endpointCard, UiKit.matchWrapTop(this, 12));
        LinearLayout endpointHeader = new LinearLayout(this);
        endpointHeader.setOrientation(LinearLayout.HORIZONTAL);
        endpointHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView endpointTitle = UiKit.label(this, "Endpoint Supabase", 12f,
                UiKit.TEXT_PRIMARY, true);
        endpointTitle.setSingleLine(true);
        endpointTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        endpointHeader.addView(endpointTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        endpointHeader.addView(UiKit.successBadge(this, "HTTPS OK"));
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
        tokenCopy.setMaxLines(2);
        tokenCopy.setEllipsize(android.text.TextUtils.TruncateAt.END);
        endpointCard.addView(tokenCopy, UiKit.matchWrapTop(this, 5));

        LinearLayout plansCard = UiKit.card(this, 12);
        body.addView(plansCard, UiKit.matchWrapTop(this, 12));
        plansCard.addView(UiKit.label(this, "Selecione o plano", 12.5f,
                UiKit.TEXT_PRIMARY, true));
        final String[] badges = {"7D", "1M", "3M", "6M", "1A"};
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
            row.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 8),
                    UiKit.dp(this, 10), UiKit.dp(this, 8));
            row.setClickable(true);
            row.setFocusable(true);

            TextView badge = UiKit.label(this, badges[i], 10f, UiKit.ACCENT, true);
            badge.setGravity(Gravity.CENTER);
            badge.setSingleLine(true);
            badge.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(badge, new LinearLayout.LayoutParams(
                    UiKit.dp(this, 38), UiKit.dp(this, 32)));

            LinearLayout description = new LinearLayout(this);
            description.setOrientation(LinearLayout.VERTICAL);
            description.setPadding(UiKit.dp(this, 9), 0, UiKit.dp(this, 5), 0);
            TextView planTitle = UiKit.label(this,
                    "Plano " + OnlineLicensePlans.labelAt(i), 11.5f,
                    UiKit.TEXT_PRIMARY, true);
            planTitle.setSingleLine(true);
            planTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
            TextView planDetail = UiKit.label(this, details[i], 9.5f,
                    UiKit.TEXT_MUTED, false);
            planDetail.setMaxLines(2);
            planDetail.setEllipsize(android.text.TextUtils.TruncateAt.END);
            description.addView(planTitle);
            description.addView(planDetail, UiKit.matchWrapTop(this, 2));
            row.addView(description, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView code = UiKit.label(this, OnlineLicensePlans.codeAt(i), 10f,
                    UiKit.TEXT_MUTED, false);
            code.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
            code.setSingleLine(true);
            code.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(code);
            onlinePlanRows[i] = row;
            onlinePlanBadges[i] = badge;
            onlinePlanCodes[i] = code;
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    selectedOnlinePlan = planIndex;
                    refreshOnlinePlanStyles();
                }
            });
            plansCard.addView(row, UiKit.matchWrapTop(this, i == 0 ? 9 : 6));
        }
        refreshOnlinePlanStyles();
        onlineAuthorizeButton = UiKit.primaryButton(this, "Autorizar emissão", 40);
        onlineAuthorizeButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                showOnlineLicenseDialog(selectedOnlinePlan);
            }
        });
        plansCard.addView(onlineAuthorizeButton, UiKit.matchWrapTop(this, 10));

        LinearLayout lastCard = UiKit.highlightGlowCard(this, 12);
        body.addView(lastCard, UiKit.matchWrapTop(this, 12));
        LinearLayout lastHeader = new LinearLayout(this);
        lastHeader.setOrientation(LinearLayout.HORIZONTAL);
        lastHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView lastTitle = UiKit.label(this, "ÚLTIMA LICENÇA ONLINE", 10.5f,
                UiKit.TEXT_PRIMARY, true);
        lastTitle.setSingleLine(true);
        lastTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        lastHeader.addView(lastTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        onlineLastBadgeTv = UiKit.accentBadge(this, "ONLINE");
        lastHeader.addView(onlineLastBadgeTv);
        lastCard.addView(lastHeader, UiKit.matchWrap());

        onlineLastStatusTv = UiKit.label(this, "", 10.5f,
                UiKit.TEXT_SECONDARY, false);
        onlineLastStatusTv.setMaxLines(2);
        onlineLastStatusTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        lastCard.addView(onlineLastStatusTv, UiKit.matchWrapTop(this, 4));
        onlineLastKeyTv = new TextView(this);
        onlineLastKeyTv.setSingleLine(true);
        onlineLastKeyTv.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        onlineLastKeyTv.setTextColor(UiKit.TEXT_PRIMARY);
        onlineLastKeyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        onlineLastKeyTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        onlineLastKeyTv.setTextIsSelectable(true);
        onlineLastKeyTv.setGravity(Gravity.CENTER);
        onlineLastKeyTv.setBackground(UiKit.box(this, UiKit.BG_INPUT,
                UiKit.BORDER_STRONG, 1, 12));
        onlineLastKeyTv.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 8),
                UiKit.dp(this, 10), UiKit.dp(this, 8));
        lastCard.addView(onlineLastKeyTv, UiKit.matchWrapTop(this, 8));

        onlineLastActions = new LinearLayout(this);
        onlineLastActions.setOrientation(LinearLayout.HORIZONTAL);
        Button copyOnline = UiKit.secondaryButton(this, "Copiar", 34);
        copyOnline.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (onlineLastKeyTv != null) copyKey(onlineLastKeyTv.getText().toString());
            }
        });
        Button shareOnline = UiKit.successButton(this, "WhatsApp", 34);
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

    private void refreshOnlinePlanStyles() {
        for (int i = 0; i < onlinePlanRows.length; i++) {
            if (onlinePlanRows[i] == null) continue;
            boolean selected = i == selectedOnlinePlan;
            onlinePlanRows[i].setBackground(UiKit.rippleBox(this,
                    selected ? Color.parseColor("#2e909292") : UiKit.BG_INPUT,
                    selected ? Color.parseColor("#56c8caca") : UiKit.BORDER,
                    1, 12, false));
            onlinePlanBadges[i].setTextColor(selected ? UiKit.ACCENT : UiKit.TEXT_SECONDARY);
            onlinePlanBadges[i].setBackground(UiKit.box(this,
                    selected ? Color.parseColor("#47c8caca") : UiKit.BG_ELEVATED,
                    selected ? Color.parseColor("#56c8caca") : UiKit.BORDER_STRONG,
                    1, 8));
            onlinePlanCodes[i].setTextColor(selected ? UiKit.ACCENT : UiKit.TEXT_MUTED);
        }
        if (onlineAuthorizeButton != null) {
            onlineAuthorizeButton.setText("Autorizar emissão");
        }
    }

    private void refreshOnlineSummary() {
        refreshOnlinePlanStyles();
        if (onlineLastStatusTv == null || onlineLastKeyTv == null || onlineLastActions == null) return;
        if (lastOnlineLicenseKey == null || !OnlineLicensePlans.isSupported(lastOnlinePlanCode)) {
            onlineLastStatusTv.setText("Nenhuma licença emitida nesta sessão.");
            if (onlineLastBadgeTv != null) onlineLastBadgeTv.setText("ONLINE");
            onlineLastKeyTv.setVisibility(View.GONE);
            onlineLastActions.setVisibility(View.GONE);
            return;
        }
        String planLabel = OnlineLicensePlans.labelForCode(lastOnlinePlanCode);
        onlineLastStatusTv.setText("Plano " + planLabel
                + " • validade a partir da primeira ativação");
        if (onlineLastBadgeTv != null) onlineLastBadgeTv.setText("Plano " + planLabel);
        onlineLastKeyTv.setText(lastOnlineLicenseKey);
        onlineLastKeyTv.setVisibility(View.VISIBLE);
        onlineLastActions.setVisibility(View.VISIBLE);
    }

    private void dismissOnlineDialogsForLock() {
        if (adminTokenInput != null) adminTokenInput.setText("");
        adminTokenInput = null;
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
        showOnlineLicenseDialog(selectedOnlinePlan, true);
    }

    private void showOnlineLicenseDialog(int initialPlanIndex) {
        showOnlineLicenseDialog(initialPlanIndex, false);
    }

    private void showOnlineLicenseDialog(int initialPlanIndex, final boolean allowPlanSelection) {
        final String configProblem = OnlineLicenseClient.configurationProblem(
                LicenseApiConfig.SUPABASE_URL, LicenseApiConfig.PUBLIC_API_KEY);
        final int defaultPlanIndex = Math.max(0,
                Math.min(OnlineLicensePlans.count() - 1, initialPlanIndex));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = UiKit.dp(this, 18);
        content.setPadding(pad, UiKit.dp(this, 8), pad, UiKit.dp(this, 8));
        scroll.addView(content, UiKit.matchWrap());

        final Spinner planSpinner;
        if (allowPlanSelection) {
            content.addView(UiKit.label(this, "Plano online", 11.5f,
                    UiKit.TEXT_SECONDARY, true));
            planSpinner = new Spinner(this);
            ArrayAdapter<String> planAdapter = new ArrayAdapter<String>(this,
                    android.R.layout.simple_spinner_item, OnlineLicensePlans.labels());
            planAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            planSpinner.setAdapter(planAdapter);
            planSpinner.setSelection(defaultPlanIndex);
            planSpinner.setBackground(UiKit.box(this, UiKit.BG_INPUT,
                    UiKit.BORDER_STRONG, 1, 99));
            planSpinner.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 4),
                    UiKit.dp(this, 12), UiKit.dp(this, 4));
            content.addView(planSpinner, UiKit.matchWrapTop(this, 6));
            content.addView(UiKit.label(this,
                    "Teste = 7 dias. Os outros planos usam meses de calendário; a validade começa na primeira ativação online.",
                    10.5f, UiKit.TEXT_MUTED, false), UiKit.matchWrapTop(this, 6));
        } else {
            planSpinner = null;
            TextView planSummary = UiKit.accentBadge(this,
                    "Plano " + OnlineLicensePlans.labelAt(defaultPlanIndex));
            content.addView(planSummary, UiKit.matchWrap());
        }

        TextView instructions = UiKit.label(this,
                "Digite o token administrativo. Ele será enviado somente ao Supabase por HTTPS e não será salvo neste aparelho.",
                10.5f, UiKit.TEXT_SECONDARY, false);
        instructions.setLineSpacing(UiKit.dp(this, 1), 1f);
        content.addView(instructions, UiKit.matchWrapTop(this, allowPlanSelection ? 8 : 10));

        final EditText tokenInput = UiKit.input(this, "Token administrativo do Supabase");
        tokenInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        tokenInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(256)});
        tokenInput.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) {
            tokenInput.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        }
        content.addView(tokenInput, UiKit.matchWrapTop(this, 8));

        final TextView status = UiKit.label(this,
                configProblem == null
                        ? "O token é pedido a cada emissão e nunca é persistido."
                        : configProblem,
                10.5f, configProblem == null ? UiKit.TEXT_MUTED : UiKit.TEXT_SECONDARY, false);
        status.setLineSpacing(UiKit.dp(this, 1), 1f);
        content.addView(status, UiKit.matchWrapTop(this, 8));

        final TextView keyOutput = new TextView(this);
        keyOutput.setTextColor(UiKit.TEXT_PRIMARY);
        keyOutput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        keyOutput.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        keyOutput.setBackground(UiKit.box(this, UiKit.BG_INPUT, UiKit.BORDER_STRONG, 1, 12));
        keyOutput.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 8),
                UiKit.dp(this, 10), UiKit.dp(this, 8));
        keyOutput.setGravity(Gravity.CENTER);
        keyOutput.setTextIsSelectable(true);
        keyOutput.setVisibility(View.GONE);
        keyOutput.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                String key = keyOutput.getText().toString();
                if (!key.isEmpty()) copyKey(key);
            }
        });
        content.addView(keyOutput, UiKit.matchWrapTop(this, 8));

        final LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setVisibility(View.GONE);
        Button copy = UiKit.secondaryButton(this, "Copiar", 36);
        copy.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                String key = keyOutput.getText().toString();
                if (!key.isEmpty()) copyKey(key);
            }
        });
        Button share = UiKit.successButton(this, "WhatsApp", 36);
        share.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                String key = keyOutput.getText().toString();
                Object code = keyOutput.getTag();
                if (!key.isEmpty() && code instanceof String
                        && OnlineLicensePlans.isSupported((String) code)) {
                    shareOnlineLicense(key, OnlineLicensePlans.labelForCode((String) code));
                }
            }
        });
        actions.addView(copy, UiKit.weightWrap(1f));
        actions.addView(UiKit.spacer(this, 8, 1));
        actions.addView(share, UiKit.weightWrap(1f));
        content.addView(actions, UiKit.matchWrapTop(this, 8));

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Autorizar emissão online")
                .setView(scroll)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Emitir", null)
                .create();
        onlineLicenseDialog = dialog;
        adminTokenInput = tokenInput;
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface ignored) {
                tokenInput.setText("");
                if (adminTokenInput == tokenInput) adminTokenInput = null;
                if (onlineLicenseDialog == dialog) onlineLicenseDialog = null;
            }
        });
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface ignored) {
                final Button issueButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                issueButton.setEnabled(configProblem == null);
                issueButton.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        if (configProblem != null) {
                            status.setText(configProblem);
                            status.setTextColor(UiKit.TEXT_SECONDARY);
                            return;
                        }
                        int index = planSpinner == null
                                ? defaultPlanIndex : planSpinner.getSelectedItemPosition();
                        final String planCode;
                        try {
                            planCode = OnlineLicensePlans.codeAt(index);
                        } catch (IllegalArgumentException e) {
                            status.setText("Selecione um plano online válido.");
                            status.setTextColor(UiKit.TEXT_SECONDARY);
                            return;
                        }
                        char[] adminToken = tokenInput.getText().toString().trim().toCharArray();
                        if (adminToken.length < 32) {
                            Arrays.fill(adminToken, '\0');
                            status.setText("O token precisa ter pelo menos 32 caracteres.");
                            status.setTextColor(UiKit.TEXT_SECONDARY);
                            tokenInput.requestFocus();
                            return;
                        }
                        tokenInput.setText("");
                        startOnlineIssue(planCode, adminToken, issueButton,
                                status, keyOutput, actions, dialog);
                    }
                });
            }
        });
        renderLastOnlineLicense(status, keyOutput, actions);
        if (configProblem != null) status.setTextColor(UiKit.TEXT_SECONDARY);
        presentDialog(dialog);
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
                            issueButton.setText("Emitir");
                            onlineDialog.setCancelable(true);
                            onlineDialog.setCanceledOnTouchOutside(true);
                            if (closeButton != null) closeButton.setEnabled(true);
                            if (result == null) {
                                status.setText(error == null
                                        ? "Falha ao emitir a licença online. Tente novamente." : error);
                                status.setTextColor(UiKit.TEXT_SECONDARY);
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
            issueButton.setText("Emitir");
            onlineDialog.setCancelable(true);
            onlineDialog.setCanceledOnTouchOutside(true);
            if (closeButton != null) closeButton.setEnabled(true);
            status.setText("Falha ao iniciar a emissão. Tente novamente.");
            status.setTextColor(UiKit.TEXT_SECONDARY);
        }
    }

    private RadioButton makeRadio(String text) {
        RadioButton rb = new RadioButton(this);
        rb.setText(text);
        rb.setTextColor(UiKit.TEXT_PRIMARY);
        rb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        rb.setMinWidth(0);
        rb.setMinimumWidth(0);
        rb.setMinHeight(UiKit.dp(this, 40));
        rb.setMinimumHeight(UiKit.dp(this, 40));
        rb.setMaxLines(2);
        rb.setGravity(Gravity.CENTER_VERTICAL);
        rb.setButtonTintList(new ColorStateList(
                new int[][] {new int[] {android.R.attr.state_checked}, new int[] {}},
                new int[] {UiKit.ACCENT, UiKit.TEXT_MUTED}));
        rb.setBackground(UiKit.radioBackground(this));
        rb.setForeground(UiKit.rippleBox(this, Color.TRANSPARENT, 0, 0, 12, false));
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
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int padding = UiKit.dp(this, 16);
        body.setPadding(padding, UiKit.dp(this, 8), padding, UiKit.dp(this, 20));
        scroll.addView(body, UiKit.matchWrap());

        LinearLayout homeHeader = new LinearLayout(this);
        homeHeader.setOrientation(LinearLayout.HORIZONTAL);
        homeHeader.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout homeTitle = new LinearLayout(this);
        homeTitle.setOrientation(LinearLayout.VERTICAL);
        TextView homeBrand = UiKit.label(this, "WAS Keygen", 18f, UiKit.TEXT_PRIMARY, true);
        homeBrand.setSingleLine(true);
        homeBrand.setEllipsize(android.text.TextUtils.TruncateAt.END);
        android.text.SpannableString brand = new android.text.SpannableString("WAS Keygen");
        brand.setSpan(new android.text.style.ForegroundColorSpan(UiKit.TEXT_SECONDARY),
                4, brand.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        homeBrand.setText(brand);
        homeTitle.addView(homeBrand);
        TextView homeSubtitle = UiKit.label(this,
                "Online + offline  •  Cofre AES-256", 10.5f, UiKit.TEXT_SECONDARY, false);
        homeSubtitle.setSingleLine(true);
        homeSubtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        homeTitle.addView(homeSubtitle, UiKit.matchWrapTop(this, 1));
        homeHeader.addView(homeTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout homeActions = new LinearLayout(this);
        homeActions.setOrientation(LinearLayout.HORIZONTAL);
        homeActions.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout settingsAction = iconActionButton(R.drawable.ic_nav_settings,
                "Abrir ajustes", new View.OnClickListener() {
                    @Override public void onClick(View view) { selectTab(TAB_SETTINGS); }
                });
        FrameLayout lockAction = iconActionButton(R.drawable.ic_lock,
                "Bloquear cofre", new View.OnClickListener() {
                    @Override public void onClick(View view) { showLocked(); }
                });
        homeActions.addView(settingsAction, new LinearLayout.LayoutParams(
                UiKit.dp(this, 32), UiKit.dp(this, 32)));
        LinearLayout.LayoutParams lockParams = new LinearLayout.LayoutParams(
                UiKit.dp(this, 32), UiKit.dp(this, 32));
        lockParams.leftMargin = UiKit.dp(this, 6);
        homeActions.addView(lockAction, lockParams);
        homeHeader.addView(homeActions, UiKit.matchWrap());
        body.addView(homeHeader, UiKit.matchWrap());

        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeRow.setGravity(Gravity.CENTER_VERTICAL);
        modeRow.addView(UiKit.activePill(this, "Offline"));
        TextView onlineMode = UiKit.pill(this, "Online", UiKit.BG_PILL,
                UiKit.BORDER, UiKit.TEXT_SECONDARY);
        onlineMode.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { selectTab(TAB_ONLINE); }
        });
        LinearLayout.LayoutParams modeParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        modeParams.leftMargin = UiKit.dp(this, 6);
        modeRow.addView(onlineMode, modeParams);
        TextView batchMode = UiKit.pill(this, "Lote", UiKit.BG_PILL,
                UiKit.BORDER, UiKit.TEXT_SECONDARY);
        batchMode.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { openBatchPicker(); }
        });
        LinearLayout.LayoutParams batchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        batchParams.leftMargin = UiKit.dp(this, 6);
        modeRow.addView(batchMode, batchParams);
        verifiedPillTv = UiKit.successBadge(this, "SHA-256");
        verifiedPillTv.setMaxWidth(UiKit.dp(this, 92));
        LinearLayout.LayoutParams verifiedParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        verifiedParams.leftMargin = UiKit.dp(this, 6);
        modeRow.addView(verifiedPillTv, verifiedParams);
        body.addView(modeRow, UiKit.matchWrapTop(this, 12));

        LinearLayout statsCard = UiKit.glowCard(this, 14);
        body.addView(statsCard, UiKit.matchWrapTop(this, 12));

        LinearLayout remainingHeader = new LinearLayout(this);
        remainingHeader.setOrientation(LinearLayout.HORIZONTAL);
        remainingHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView remainingLabel = UiKit.label(this, "Chaves restantes", 11f,
                UiKit.TEXT_SECONDARY, false);
        remainingLabel.setSingleLine(true);
        remainingLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        remainingHeader.addView(remainingLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nextPillTv = UiKit.activePill(this, "Próx. #2000 ↓");
        nextPillTv.setMaxWidth(UiKit.dp(this, 110));
        remainingHeader.addView(nextPillTv);
        statsCard.addView(remainingHeader, UiKit.matchWrap());

        statRemainTv = UiKit.label(this, "0", 28f, UiKit.TEXT_PRIMARY, true);
        statRemainTv.setIncludeFontPadding(false);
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
        orderPillTv.setSingleLine(true);
        orderPillTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        orderMetric.addView(orderPillTv, UiKit.matchWrapTop(this, 2));
        metrics.addView(orderMetric, UiKit.weightWrap(1f));

        LinearLayout issueCard = UiKit.card(this, 12);
        body.addView(issueCard, UiKit.matchWrapTop(this, 12));
        LinearLayout issueHeading = new LinearLayout(this);
        issueHeading.setOrientation(LinearLayout.HORIZONTAL);
        issueHeading.setGravity(Gravity.CENTER_VERTICAL);
        TextView issueTitle = UiKit.label(this, "Gerar chave offline", 12.5f,
                UiKit.TEXT_PRIMARY, true);
        issueTitle.setSingleLine(true);
        issueTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        issueHeading.addView(issueTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        issueHeading.addView(UiKit.accentBadge(this, "WAS1"));
        issueCard.addView(issueHeading, UiKit.matchWrap());

        noteInput = UiKit.input(this, "Cliente / observação (ex.: Pix)");
        noteInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        issueCard.addView(noteInput, UiKit.matchWrapTop(this, 8));

        generateBtn = UiKit.primaryButton(this, "Gerar próxima chave", 36);
        generateBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { onGenerateClick(); }
        });
        issueCard.addView(generateBtn, UiKit.matchWrapTop(this, 8));

        resultCard = UiKit.highlightGlowCard(this, 12);
        body.addView(resultCard, UiKit.matchWrapTop(this, 12));

        LinearLayout resultHeader = new LinearLayout(this);
        resultHeader.setOrientation(LinearLayout.HORIZONTAL);
        resultHeader.setGravity(Gravity.CENTER_VERTICAL);
        resultMetaTv = UiKit.label(this, "ÚLTIMA EMITIDA", 9.5f, UiKit.ACCENT, true);
        resultMetaTv.setSingleLine(true);
        resultMetaTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        resultHeader.addView(resultMetaTv, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        resultIssuedBadgeTv = UiKit.successBadge(this, "Emitida");
        resultHeader.addView(resultIssuedBadgeTv);
        resultCard.addView(resultHeader, UiKit.matchWrap());

        resultNoteTv = UiKit.label(this, "Nenhuma chave emitida neste lote ainda.",
                10.5f, UiKit.TEXT_MUTED, false);
        resultNoteTv.setMaxLines(2);
        resultNoteTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        resultCard.addView(resultNoteTv, UiKit.matchWrapTop(this, 3));

        resultKeyTv = new TextView(this);
        resultKeyTv.setTextColor(UiKit.TEXT_PRIMARY);
        resultKeyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        resultKeyTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        resultKeyTv.setSingleLine(true);
        resultKeyTv.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        resultKeyTv.setBackground(UiKit.box(this, UiKit.BG_INPUT,
                UiKit.BORDER_STRONG, 1, 13));
        resultKeyTv.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 8),
                UiKit.dp(this, 10), UiKit.dp(this, 8));
        resultKeyTv.setGravity(Gravity.CENTER);
        resultKeyTv.setTextIsSelectable(true);
        resultKeyTv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                String key = resultKeyTv.getText().toString();
                if (vault.lastIssuedIndex >= 0
                        && vault.getIssued(vault.lastIssuedIndex) != null
                        && !key.isEmpty()) copyKey(key);
            }
        });
        resultCard.addView(resultKeyTv, UiKit.matchWrapTop(this, 8));

        resultActions = new LinearLayout(this);
        resultActions.setOrientation(LinearLayout.HORIZONTAL);
        resultCard.addView(resultActions, UiKit.matchWrapTop(this, 8));
        Button copyButton = UiKit.secondaryButton(this, "Copiar", 34);
        copyButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        copyButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                String key = resultKeyTv.getText().toString();
                if (!key.isEmpty()) copyKey(key);
            }
        });
        Button whatsappButton = UiKit.successButton(this, "WhatsApp", 34);
        whatsappButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        whatsappButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                String key = resultKeyTv.getText().toString();
                if (!key.isEmpty()) shareWhatsApp(key);
            }
        });
        shareResultButton = UiKit.secondaryButton(this, "Enviar", 34);
        shareResultButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        shareResultButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                String key = resultKeyTv.getText().toString();
                if (!key.isEmpty()) shareText(vault.buildShareMessage(key), "Enviar chave");
            }
        });
        resultActionButtons[0] = copyButton;
        resultActionButtons[1] = whatsappButton;
        resultActionButtons[2] = shareResultButton;
        resultActions.addView(copyButton, UiKit.weightWrap(1f));
        resultActions.addView(UiKit.spacer(this, 6, 1));
        resultActions.addView(whatsappButton, UiKit.weightWrap(1f));
        resultActions.addView(UiKit.spacer(this, 6, 1));
        resultActions.addView(shareResultButton, UiKit.weightWrap(1f));

        LinearLayout chartCard = UiKit.card(this, 12);
        body.addView(chartCard, UiKit.matchWrapTop(this, 12));
        LinearLayout chartTitle = new LinearLayout(this);
        chartTitle.setOrientation(LinearLayout.HORIZONTAL);
        chartTitle.setGravity(Gravity.CENTER_VERTICAL);
        TextView chartTitleTv = UiKit.label(this, "Emissões", 12.5f,
                UiKit.TEXT_PRIMARY, true);
        chartTitleTv.setSingleLine(true);
        chartTitleTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chartTitle.addView(chartTitleTv, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String[] rangeLabels = {"7D", "1M", "6M", "1A"};
        for (int i = 0; i < rangeLabels.length; i++) {
            final int rangeIndex = i;
            TextView rangeButton = UiKit.label(this, rangeLabels[i], 9.5f,
                    UiKit.TEXT_MUTED, true);
            rangeButton.setGravity(Gravity.CENTER);
            rangeButton.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 3),
                    UiKit.dp(this, 8), UiKit.dp(this, 3));
            rangeButton.setMinHeight(UiKit.dp(this, 24));
            rangeButton.setClickable(true);
            rangeButton.setFocusable(true);
            rangeButton.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { setChartRange(rangeIndex); }
            });
            chartRangeButtons[i] = rangeButton;
            LinearLayout.LayoutParams rangeParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(this, 24));
            if (i > 0) rangeParams.leftMargin = UiKit.dp(this, 4);
            chartTitle.addView(rangeButton, rangeParams);
        }
        chartCard.addView(chartTitle, UiKit.matchWrap());

        LinearLayout chartInfoRow = new LinearLayout(this);
        chartInfoRow.setOrientation(LinearLayout.HORIZONTAL);
        chartInfoRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout chartInfo = new LinearLayout(this);
        chartInfo.setOrientation(LinearLayout.HORIZONTAL);
        chartInfo.setGravity(Gravity.CENTER_VERTICAL);
        chartInfo.setPadding(UiKit.dp(this, 9), UiKit.dp(this, 5),
                UiKit.dp(this, 9), UiKit.dp(this, 5));
        chartInfo.setBackground(UiKit.box(this, UiKit.BG_ELEVATED,
                UiKit.BORDER_STRONG, 1, 12));
        LinearLayout chartInfoCopy = new LinearLayout(this);
        chartInfoCopy.setOrientation(LinearLayout.VERTICAL);
        chartInfoLabelTv = UiKit.label(this, "", 9.5f, UiKit.TEXT_MUTED, false);
        chartInfoLabelTv.setSingleLine(true);
        chartInfoLabelTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chartInfoValueTv = UiKit.label(this, "0 emissões", 11.5f, UiKit.TEXT_PRIMARY, true);
        chartInfoValueTv.setSingleLine(true);
        chartInfoValueTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chartInfoCopy.addView(chartInfoLabelTv);
        chartInfoCopy.addView(chartInfoValueTv, UiKit.matchWrapTop(this, 1));
        chartInfo.addView(chartInfoCopy, UiKit.weightWrap(1f));
        chartTrendTv = UiKit.accentBadge(this, "0%");
        LinearLayout.LayoutParams trendParams = UiKit.matchWrap();
        trendParams.leftMargin = UiKit.dp(this, 7);
        chartInfo.addView(chartTrendTv, trendParams);
        chartInfoRow.addView(chartInfo, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        chartHintTv = UiKit.label(this, "Toque nos pontos", 9.5f, UiKit.TEXT_MUTED, false);
        chartHintTv.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        chartHintTv.setSingleLine(true);
        chartHintTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chartInfoRow.addView(chartHintTv, UiKit.matchWrap());
        chartCard.addView(chartInfoRow, UiKit.matchWrapTop(this, 8));

        issuedChartView = new IssuedChartView(this);
        chartCard.addView(issuedChartView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 92)));
        chartLabelsRow = new LinearLayout(this);
        chartLabelsRow.setOrientation(LinearLayout.HORIZONTAL);
        chartLabelsRow.setGravity(Gravity.CENTER_VERTICAL);
        chartCard.addView(chartLabelsRow, UiKit.matchWrapTop(this, 2));
        setChartRange(chartRange);

        LinearLayout onlineCard = UiKit.featureCard(this, 14);
        onlineCard.setGravity(Gravity.CENTER_HORIZONTAL);
        body.addView(onlineCard, UiKit.matchWrapTop(this, 12));
        TextView onlineTitle = UiKit.label(this, "Licenças Online via Supabase", 12f,
                UiKit.TEXT_PRIMARY, true);
        onlineTitle.setGravity(Gravity.CENTER);
        onlineCard.addView(onlineTitle, UiKit.matchWrap());
        TextView onlineCopy = UiKit.label(this,
                "Emita planos Teste, 1m, 3m, 6m ou 12m por HTTPS sem salvar o token.",
                10f, UiKit.TEXT_SECONDARY, false);
        onlineCopy.setGravity(Gravity.CENTER);
        onlineCopy.setLineSpacing(UiKit.dp(this, 1), 1f);
        onlineCopy.setMaxLines(2);
        onlineCopy.setEllipsize(android.text.TextUtils.TruncateAt.END);
        onlineCard.addView(onlineCopy, UiKit.matchWrapTop(this, 8));
        Button onlineButton = UiKit.primaryButton(this, "Emitir licença online", 32);
        onlineButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        onlineButton.setPadding(UiKit.dp(this, 16), 0, UiKit.dp(this, 16), 0);
        onlineButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { selectTab(TAB_ONLINE); }
        });
        LinearLayout.LayoutParams onlineButtonParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(this, 32));
        onlineButtonParams.topMargin = UiKit.dp(this, 8);
        onlineCard.addView(onlineButton, onlineButtonParams);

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

    private static final class ChartData {
        final String[] labels;
        final String[] descriptions;
        final int[] values;
        final long[] starts;
        final long[] ends;

        ChartData(String[] labels, String[] descriptions, int[] values, long[] starts, long[] ends) {
            this.labels = labels;
            this.descriptions = descriptions;
            this.values = values;
            this.starts = starts;
            this.ends = ends;
        }
    }

    private void setChartRange(int range) {
        chartRange = Math.max(0, Math.min(3, range));
        for (int i = 0; i < chartRangeButtons.length; i++) {
            boolean selected = i == chartRange;
            TextView button = chartRangeButtons[i];
            if (button == null) continue;
            button.setTextColor(selected ? UiKit.TEXT_PRIMARY : UiKit.TEXT_MUTED);
            button.setBackground(selected
                    ? UiKit.gradientBox(this,
                            new int[] {Color.parseColor("#909292"), Color.parseColor("#555757")},
                            Color.parseColor("#a6a8a8"), 1, 99)
                    : UiKit.rippleBox(this, UiKit.BG_PILL, UiKit.BORDER, 1, 99, false));
        }
        refreshChartData(true);
    }

    private ChartData buildChartData(int range) {
        java.util.Locale ptBr = new java.util.Locale("pt", "BR");
        java.util.Calendar today = java.util.Calendar.getInstance();
        today.set(java.util.Calendar.HOUR_OF_DAY, 0);
        today.set(java.util.Calendar.MINUTE, 0);
        today.set(java.util.Calendar.SECOND, 0);
        today.set(java.util.Calendar.MILLISECOND, 0);
        int count = range == 0 ? 7 : (range == 1 ? 4 : 6);
        String[] labels = new String[count];
        String[] descriptions = new String[count];
        int[] values = new int[count];
        long[] starts = new long[count];
        long[] ends = new long[count];
        java.util.Calendar monthStart = (java.util.Calendar) today.clone();
        monthStart.set(java.util.Calendar.DAY_OF_MONTH, 1);

        for (int i = 0; i < count; i++) {
            java.util.Calendar start = (java.util.Calendar) today.clone();
            java.util.Calendar end = (java.util.Calendar) today.clone();
            if (range == 0) {
                start.add(java.util.Calendar.DAY_OF_MONTH, i - 6);
                end.setTimeInMillis(start.getTimeInMillis());
                end.add(java.util.Calendar.DAY_OF_MONTH, 1);
                labels[i] = capitalizeChartLabel(new java.text.SimpleDateFormat("EEE", ptBr)
                        .format(start.getTime()));
                descriptions[i] = labels[i] + " • últ. sem.";
            } else if (range == 1) {
                start.add(java.util.Calendar.DAY_OF_MONTH, -27 + i * 7);
                end.setTimeInMillis(start.getTimeInMillis());
                end.add(java.util.Calendar.DAY_OF_MONTH, 7);
                labels[i] = "S" + (i + 1);
                descriptions[i] = "Semana " + (i + 1);
            } else if (range == 2) {
                start.setTimeInMillis(monthStart.getTimeInMillis());
                start.add(java.util.Calendar.MONTH, i - 5);
                end.setTimeInMillis(start.getTimeInMillis());
                end.add(java.util.Calendar.MONTH, 1);
                labels[i] = chartMonthLabel(start, ptBr);
                descriptions[i] = chartMonthLabel(start, ptBr) + " "
                        + new java.text.SimpleDateFormat("yyyy", ptBr).format(start.getTime());
            } else if (i < 5) {
                start.setTimeInMillis(monthStart.getTimeInMillis());
                start.add(java.util.Calendar.MONTH, -11 + i * 2);
                end.setTimeInMillis(start.getTimeInMillis());
                end.add(java.util.Calendar.MONTH, 2);
                labels[i] = chartMonthLabel(start, ptBr);
                descriptions[i] = chartMonthLabel(start, ptBr) + " – "
                        + chartMonthLabel(end, ptBr);
            } else {
                start.setTimeInMillis(monthStart.getTimeInMillis());
                start.add(java.util.Calendar.MONTH, -1);
                end.setTimeInMillis(monthStart.getTimeInMillis());
                end.add(java.util.Calendar.MONTH, 1);
                labels[i] = chartMonthLabel(today, ptBr);
                descriptions[i] = chartMonthLabel(start, ptBr) + " – "
                        + chartMonthLabel(today, ptBr);
            }
            starts[i] = start.getTimeInMillis();
            ends[i] = end.getTimeInMillis();
        }

        for (VaultModel.IssuedEntry entry : vault.getHistorySorted("")) {
            if (entry.issuedAtMs <= 0L) continue;
            for (int i = 0; i < count; i++) {
                if (entry.issuedAtMs >= starts[i] && entry.issuedAtMs < ends[i]) {
                    values[i]++;
                    break;
                }
            }
        }
        return new ChartData(labels, descriptions, values, starts, ends);
    }

    private String chartMonthLabel(java.util.Calendar date, java.util.Locale locale) {
        return capitalizeChartLabel(new java.text.SimpleDateFormat("MMM", locale).format(date.getTime()));
    }

    private String capitalizeChartLabel(String raw) {
        String clean = raw == null ? "" : raw.replace(".", "").trim();
        if (clean.isEmpty()) return clean;
        return clean.substring(0, 1).toUpperCase(new java.util.Locale("pt", "BR"))
                + clean.substring(1).toLowerCase(new java.util.Locale("pt", "BR"));
    }

    private void refreshChartData(boolean resetSelection) {
        chartData = buildChartData(chartRange);
        if (chartData.values.length == 0) return;
        if (resetSelection) chartSelectedIndex = chartData.values.length / 2;
        chartSelectedIndex = Math.max(0, Math.min(chartData.values.length - 1, chartSelectedIndex));
        if (issuedChartView != null) {
            issuedChartView.setSeries(chartData.values, chartSelectedIndex);
        }
        if (chartLabelsRow != null) {
            chartLabelsRow.removeAllViews();
            chartLabelViews.clear();
            for (int i = 0; i < chartData.labels.length; i++) {
                final int index = i;
                TextView label = UiKit.label(this, chartData.labels[i], 9.5f,
                        UiKit.TEXT_MUTED, false);
                label.setGravity(Gravity.CENTER);
                label.setSingleLine(true);
                label.setClickable(true);
                label.setFocusable(true);
                label.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) { selectChartPoint(index); }
                });
                chartLabelViews.add(label);
                chartLabelsRow.addView(label, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
        }
        updateChartSelection();
    }

    private static boolean hasPositiveValue(int[] values) {
        if (values == null) return false;
        for (int value : values) {
            if (value > 0) return true;
        }
        return false;
    }

    private void selectChartPoint(int index) {
        if (chartData == null || chartData.values.length == 0) return;
        chartSelectedIndex = Math.max(0, Math.min(chartData.values.length - 1, index));
        if (issuedChartView != null) issuedChartView.setSelectedIndex(chartSelectedIndex);
        updateChartSelection();
    }

    private void updateChartSelection() {
        if (chartData == null || chartData.values.length == 0) return;
        int index = Math.max(0, Math.min(chartData.values.length - 1, chartSelectedIndex));
        if (chartInfoLabelTv != null) chartInfoLabelTv.setText(chartData.descriptions[index]);
        boolean hasEmissions = hasPositiveValue(chartData.values);
        if (chartInfoValueTv != null) {
            chartInfoValueTv.setText(chartData.values[index] + " emissões");
        }
        if (chartHintTv != null) {
            chartHintTv.setVisibility(hasEmissions ? View.VISIBLE : View.GONE);
            if (hasEmissions) chartHintTv.setText("Toque nos pontos");
        }
        if (chartTrendTv != null) {
            chartTrendTv.setVisibility(hasEmissions ? View.VISIBLE : View.GONE);
            String trend = "0%";
            if (index > 0) {
                int previous = chartData.values[index - 1];
                int current = chartData.values[index];
                if (previous == 0 && current > 0) {
                    trend = "Novo";
                } else if (previous > 0) {
                    int percent = Math.round((current - previous) * 100f / previous);
                    trend = (percent > 0 ? "+" : "") + percent + "%";
                }
            }
            chartTrendTv.setText(trend);
            chartTrendTv.setTextColor(UiKit.TEXT_SECONDARY);
            chartTrendTv.setBackground(UiKit.box(this, UiKit.BG_ELEVATED,
                    UiKit.BORDER_STRONG, 1, 99));
        }
        for (int i = 0; i < chartLabelViews.size(); i++) {
            boolean selected = i == index;
            chartLabelViews.get(i).setTextColor(selected ? UiKit.ACCENT : UiKit.TEXT_MUTED);
            chartLabelViews.get(i).setTypeface(Typeface.DEFAULT,
                    selected ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private final class IssuedChartView extends View {
        private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint areaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pointHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint guidePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint emptyStatePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int[] values = new int[0];
        private int selectedIndex;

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
            pointHaloPaint.setColor(Color.parseColor("#47c8caca"));
            pointHaloPaint.setStyle(Paint.Style.FILL);
            guidePaint.setColor(Color.parseColor("#66ffffff"));
            guidePaint.setStyle(Paint.Style.STROKE);
            guidePaint.setStrokeWidth(UiKit.dp(MainActivity.this, 1));
            guidePaint.setPathEffect(new android.graphics.DashPathEffect(
                    new float[] {UiKit.dp(MainActivity.this, 3), UiKit.dp(MainActivity.this, 3)}, 0));
            emptyStatePaint.setColor(UiKit.TEXT_MUTED);
            emptyStatePaint.setTextAlign(Paint.Align.CENTER);
            emptyStatePaint.setTextSize(TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_SP, 10.5f,
                    MainActivity.this.getResources().getDisplayMetrics()));
            emptyStatePaint.setTypeface(Typeface.DEFAULT);
            setClickable(true);
            setContentDescription("Gráfico interativo de emissões WAS1 por período");
        }

        void setSeries(int[] next, int selected) {
            values = next == null ? new int[0] : next.clone();
            selectedIndex = Math.max(0, Math.min(Math.max(0, values.length - 1), selected));
            setContentDescription(hasPositiveValue(values)
                    ? "Gráfico interativo de emissões WAS1 por período"
                    : "Gráfico de emissões: 0 emissões no período");
            invalidate();
        }

        void setSelectedIndex(int selected) {
            selectedIndex = Math.max(0, Math.min(Math.max(0, values.length - 1), selected));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float left = UiKit.dp(MainActivity.this, 5);
            float right = getWidth() - UiKit.dp(MainActivity.this, 5);
            float top = UiKit.dp(MainActivity.this, 9);
            float bottom = getHeight() - UiKit.dp(MainActivity.this, 9);
            if (right <= left || bottom <= top || values.length == 0) return;

            float middle = (top + bottom) / 2f;
            canvas.drawLine(left, top, right, top, gridPaint);
            canvas.drawLine(left, middle, right, middle, gridPaint);
            canvas.drawLine(left, bottom, right, bottom, gridPaint);

            if (!hasPositiveValue(values)) {
                float textY = middle - (emptyStatePaint.ascent() + emptyStatePaint.descent()) / 2f;
                canvas.drawText("0 emissões no período", (left + right) / 2f,
                        textY, emptyStatePaint);
                return;
            }

            int max = 1;
            for (int value : values) max = Math.max(max, value);
            float maxWithHeadroom = max * 1.2f;
            float step = (right - left) / Math.max(1, values.length - 1);
            float[] xs = new float[values.length];
            float[] ys = new float[values.length];
            for (int i = 0; i < values.length; i++) {
                xs[i] = left + step * i;
                ys[i] = bottom - ((bottom - top) * values[i] / maxWithHeadroom);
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

            int selected = Math.max(0, Math.min(values.length - 1, selectedIndex));
            canvas.drawLine(xs[selected], ys[selected], xs[selected], bottom, guidePaint);
            canvas.drawCircle(xs[selected], ys[selected], UiKit.dp(MainActivity.this, 8), pointHaloPaint);
            canvas.drawCircle(xs[selected], ys[selected], UiKit.dp(MainActivity.this, 3.8f), pointPaint);
        }

        @Override
        public boolean onTouchEvent(android.view.MotionEvent event) {
            if (event.getAction() == android.view.MotionEvent.ACTION_UP
                    && values.length > 0 && hasPositiveValue(values)) {
                float left = UiKit.dp(MainActivity.this, 5);
                float right = getWidth() - UiKit.dp(MainActivity.this, 5);
                float step = (right - left) / Math.max(1, values.length - 1);
                int selected = Math.round((event.getX() - left) / Math.max(1f, step));
                selectChartPoint(selected);
                performClick();
                return true;
            }
            return true;
        }

        @Override
        public boolean performClick() {
            super.performClick();
            return true;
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
        if (issuedChartView != null) refreshChartData(false);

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
            String nextDirection = vault.orderMode == VaultModel.MODE_FORWARD
                    || vault.orderMode == VaultModel.MODE_CUSTOM_UP ? "↑" : "↓";
            nextPillTv.setText("Próx. #" + (nextIdx + 1) + " " + nextDirection);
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
        verifiedPillTv.setText(officialBatch ? "SHA-256 OK" : "Lote importado");
        verifiedPillTv.setTextColor(officialBatch ? UiKit.SUCCESS : UiKit.ACCENT);
        verifiedPillTv.setBackground(UiKit.box(this,
                officialBatch ? UiKit.SUCCESS_BG : Color.parseColor("#2e909292"),
                officialBatch ? UiKit.SUCCESS_BORDER : Color.parseColor("#56c8caca"),
                1, 99));

        VaultModel.IssuedEntry lastEntry = vault.lastIssuedIndex >= 0
                ? vault.getIssued(vault.lastIssuedIndex) : null;
        boolean hasLastEntry = lastEntry != null;
        resultCard.setVisibility(View.VISIBLE);
        resultIssuedBadgeTv.setVisibility(hasLastEntry ? View.VISIBLE : View.GONE);
        for (Button action : resultActionButtons) {
            if (action != null) {
                action.setEnabled(hasLastEntry);
                action.setAlpha(hasLastEntry ? 1f : 0.48f);
            }
        }
        if (hasLastEntry) {
            resultMetaTv.setText("ÚLTIMA EMITIDA  •  CHAVE #" + (lastEntry.index + 1)
                    + (lastEntry.issuedAtMs > 0
                    ? "  •  " + dateFmt.format(new Date(lastEntry.issuedAtMs)) : ""));
            if (lastEntry.note.isEmpty()) {
                resultNoteTv.setVisibility(View.GONE);
            } else {
                resultNoteTv.setVisibility(View.VISIBLE);
                resultNoteTv.setTextColor(UiKit.TEXT_SECONDARY);
                resultNoteTv.setText("Cliente/nota: " + lastEntry.note);
            }
            resultKeyTv.setText(vault.getKey(lastEntry.index));
            resultKeyTv.setClickable(true);
        } else {
            resultMetaTv.setText("ÚLTIMA EMITIDA");
            resultNoteTv.setVisibility(View.VISIBLE);
            resultNoteTv.setTextColor(UiKit.TEXT_MUTED);
            resultNoteTv.setText("Nenhuma chave emitida neste lote ainda.");
            resultKeyTv.setText("Aguardando a primeira emissão");
            resultKeyTv.setClickable(false);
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
        col.setPadding(p, UiKit.dp(this, 8), p, 0);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.addView(UiKit.label(this, "Histórico", 18f, UiKit.TEXT_PRIMARY, true));
        historySummaryTv = UiKit.label(this, "0 de 0 emitidas", 10.5f,
                UiKit.TEXT_SECONDARY, false);
        historySummaryTv.setSingleLine(true);
        historySummaryTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleCol.addView(historySummaryTv, UiKit.matchWrapTop(this, 2));
        header.addView(titleCol, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        historyCountTv = UiKit.accentBadge(this, "0 chaves");
        header.addView(historyCountTv, UiKit.matchWrap());
        col.addView(header, UiKit.matchWrap());

        historySearchEt = UiKit.input(this, "Buscar cliente, #número ou chave...");
        Drawable searchIcon = getDrawable(R.drawable.ic_search).mutate();
        searchIcon.setColorFilter(UiKit.TEXT_MUTED, PorterDuff.Mode.SRC_IN);
        searchIcon.setBounds(0, 0, UiKit.dp(this, 16), UiKit.dp(this, 16));
        historySearchEt.setCompoundDrawablePadding(UiKit.dp(this, 8));
        historySearchEt.setCompoundDrawablesRelative(searchIcon, null, null, null);
        historySearchEt.setEllipsize(android.text.TextUtils.TruncateAt.END);
        historySearchEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refreshHistory(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        col.addView(historySearchEt, UiKit.matchWrapTop(this, 9));

        android.widget.HorizontalScrollView filtersScroll = new android.widget.HorizontalScrollView(this);
        filtersScroll.setHorizontalScrollBarEnabled(false);
        filtersScroll.setVerticalScrollBarEnabled(false);
        filtersScroll.setFillViewport(false);
        LinearLayout filters = new LinearLayout(this);
        filters.setOrientation(LinearLayout.HORIZONTAL);
        String[] filterLabels = {"Todas", "Recentes", "Com nota", "PC / Manual"};
        for (int i = 0; i < filterLabels.length; i++) {
            final int filterIndex = i;
            TextView filter = UiKit.pill(this, filterLabels[i], UiKit.BG_PILL,
                    UiKit.BORDER, UiKit.TEXT_SECONDARY);
            filter.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            filter.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 4),
                    UiKit.dp(this, 10), UiKit.dp(this, 4));
            historyFilterButtons[i] = filter;
            filter.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    historyFilter = filterIndex;
                    refreshHistoryFilterStyles();
                    refreshHistory();
                }
            });
            LinearLayout.LayoutParams filterParams = UiKit.matchWrap();
            if (i > 0) filterParams.leftMargin = UiKit.dp(this, 6);
            filters.addView(filter, filterParams);
        }
        filtersScroll.addView(filters, new android.widget.HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(filtersScroll, UiKit.matchWrapTop(this, 8));
        refreshHistoryFilterStyles();

        historyEmptyTv = UiKit.label(this, "Nenhuma chave emitida ainda.", 12f,
                UiKit.TEXT_MUTED, false);
        historyEmptyTv.setGravity(Gravity.CENTER);
        historyEmptyTv.setMaxLines(2);
        historyEmptyTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        historyEmptyTv.setPadding(0, UiKit.dp(this, 36), 0, 0);
        historyEmptyTv.setVisibility(View.GONE);
        col.addView(historyEmptyTv, UiKit.matchWrap());

        historyListView = new ListView(this);
        historyListView.setBackgroundColor(Color.TRANSPARENT);
        historyListView.setVerticalScrollBarEnabled(false);
        historyListView.setCacheColorHint(Color.TRANSPARENT);
        historyListView.setDivider(new ColorDrawable(Color.TRANSPARENT));
        historyListView.setDividerHeight(UiKit.dp(this, 8));
        historyListView.setSelector(new ColorDrawable(0));
        historyListView.setClipToPadding(false);
        historyListView.setPadding(0, UiKit.dp(this, 8), 0, UiKit.dp(this, 20));
        historyListView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        historyAdapter = new HistoryAdapter();
        historyListView.setAdapter(historyAdapter);
        col.addView(historyListView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        return col;
    }

    private void refreshHistoryFilterStyles() {
        for (int i = 0; i < historyFilterButtons.length; i++) {
            TextView button = historyFilterButtons[i];
            if (button == null) continue;
            boolean selected = i == historyFilter;
            button.setTextColor(selected ? UiKit.TEXT_PRIMARY : UiKit.TEXT_SECONDARY);
            button.setBackground(selected
                    ? UiKit.gradientBox(this,
                            new int[] {Color.parseColor("#909292"), Color.parseColor("#555757")},
                            Color.parseColor("#a6a8a8"), 1, 99)
                    : UiKit.rippleBox(this, UiKit.BG_INPUT, UiKit.BORDER, 1, 99, false));
        }
    }

    private void refreshHistory() {
        String q = historySearchEt.getText().toString();
        List<VaultModel.IssuedEntry> matching = vault.getHistorySorted(q);
        filteredHistory.clear();
        long now = System.currentTimeMillis();
        for (VaultModel.IssuedEntry entry : matching) {
            boolean include;
            if (historyFilter == 1) {
                include = entry.issuedAtMs > 0L && entry.issuedAtMs <= now
                        && now - entry.issuedAtMs <= 7L * 24L * 60L * 60L * 1000L;
            } else if (historyFilter == 2) {
                include = !entry.note.trim().isEmpty();
            } else if (historyFilter == 3) {
                String note = entry.note.toLowerCase(Locale.US);
                include = note.contains("pc") || note.contains("manual") || note.contains("marcada");
            } else {
                include = true;
            }
            if (include) filteredHistory.add(entry);
        }

        int totalIssued = vault.issuedCount();
        historyCountTv.setText(totalIssued + " chave" + (totalIssued == 1 ? "" : "s"));
        historySummaryTv.setText(filteredHistory.size() + " de " + totalIssued + " emitidas");
        historyEmptyTv.setVisibility(filteredHistory.isEmpty() ? View.VISIBLE : View.GONE);
        historyEmptyTv.setText(totalIssued == 0
                ? "Nenhuma chave emitida ainda."
                : "Nenhum resultado para este filtro ou busca.");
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

            LinearLayout card = new LinearLayout(MainActivity.this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(UiKit.box(MainActivity.this, UiKit.BG_CARD,
                    UiKit.BORDER, 1, 16));
            card.setElevation(UiKit.dp(MainActivity.this, 1));
            int cardPadding = UiKit.dp(MainActivity.this, 10);
            card.setPadding(cardPadding, cardPadding, cardPadding, cardPadding);
            LinearLayout content = new LinearLayout(MainActivity.this);
            content.setOrientation(LinearLayout.HORIZONTAL);
            content.setGravity(Gravity.CENTER_VERTICAL);

            FrameLayout iconBox = new FrameLayout(MainActivity.this);
            iconBox.setBackground(UiKit.box(MainActivity.this, UiKit.BG_ELEVATED,
                    UiKit.BORDER_STRONG, 1, 12));
            ImageView keyIcon = new ImageView(MainActivity.this);
            keyIcon.setImageResource(R.drawable.ic_key);
            keyIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            keyIcon.setColorFilter(UiKit.ACCENT, PorterDuff.Mode.SRC_IN);
            iconBox.addView(keyIcon, new FrameLayout.LayoutParams(
                    UiKit.dp(MainActivity.this, 16), UiKit.dp(MainActivity.this, 16),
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
                    entry.issuedAtMs > 0 ? shortDateFmt.format(new Date(entry.issuedAtMs)) : "—",
                    9.5f, UiKit.TEXT_MUTED, false);
            date.setGravity(Gravity.RIGHT);
            meta.addView(number);
            meta.addView(date, UiKit.matchWrapTop(MainActivity.this, 2));
            content.addView(meta, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            card.addView(content, UiKit.matchWrap());

            card.setForeground(UiKit.rippleBox(MainActivity.this, Color.TRANSPARENT,
                    0, 0, 16, false));
            card.setClickable(true);
            card.setFocusable(true);
            card.setContentDescription("Chave #" + (entry.index + 1) + ". "
                    + (entry.note.isEmpty() ? "Sem observação" : entry.note)
                    + ". Toque para abrir ações.");
            card.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { showHistoryOptions(entry, key); }
            });
            return card;
        }
    }

    private void showHistoryOptions(final VaultModel.IssuedEntry entry, final String key) {
        String[] opts = new String[] {
                "Copiar chave",
                "WhatsApp",
                "Enviar…",
                "Editar cliente / observação",
                "Desmarcar como emitida"
        };
        showStyledDialog(new AlertDialog.Builder(this)
                .setTitle("Ações — Chave #" + (entry.index + 1))
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            copyKey(key);
                        } else if (which == 1) {
                            shareWhatsApp(key);
                        } else if (which == 2) {
                            shareText(vault.buildShareMessage(key), "Enviar chave");
                        } else if (which == 3) {
                            showEditNoteDialog(entry);
                        } else {
                            confirmUnissue(entry);
                        }
                    }
                })
                .setNegativeButton("Cancelar", null));
    }

    private void showEditNoteDialog(final VaultModel.IssuedEntry entry) {
        final EditText et = UiKit.input(this, "Cliente / observação");
        et.setText(entry.note);
        et.setSelection(et.getText().length());
        FrameLayout wrap = dialogPad(et);
        showStyledDialog(new AlertDialog.Builder(this)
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
                .setNegativeButton("Cancelar", null));
    }

    private void confirmUnissue(final VaultModel.IssuedEntry entry) {
        showStyledDialog(new AlertDialog.Builder(this)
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
                .setNegativeButton("Cancelar", null));
    }

    // =========================================================================
    // ABA AJUSTES
    // =========================================================================

    private ScrollView buildSettingsView() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int padding = UiKit.dp(this, 16);
        body.setPadding(padding, UiKit.dp(this, 8), padding, UiKit.dp(this, 20));
        scroll.addView(body, UiKit.matchWrap());

        body.addView(UiKit.label(this, "Ajustes", 18f, UiKit.TEXT_PRIMARY, true));
        body.addView(UiKit.label(this,
                "Ordem, backup, segurança e preferências", 10.5f,
                UiKit.TEXT_SECONDARY, false), UiKit.matchWrapTop(this, 3));

        LinearLayout orderCard = UiKit.card(this, 12);
        body.addView(orderCard, UiKit.matchWrapTop(this, 10));
        orderCard.addView(UiKit.label(this, "Ordem de emissão & PC", 12.5f,
                UiKit.TEXT_PRIMARY, true));
        settingsOrderSummaryTv = UiKit.label(this, "", 10f,
                UiKit.ACCENT, false);
        settingsOrderSummaryTv.setLineSpacing(UiKit.dp(this, 1), 1f);
        settingsOrderSummaryTv.setMaxLines(2);
        settingsOrderSummaryTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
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

        LinearLayout backupCard = UiKit.card(this, 12);
        body.addView(backupCard, UiKit.matchWrapTop(this, 10));
        LinearLayout backupHeader = new LinearLayout(this);
        backupHeader.setOrientation(LinearLayout.HORIZONTAL);
        backupHeader.setGravity(Gravity.CENTER_VERTICAL);
        backupHeader.addView(UiKit.label(this, "Backup de emitidas", 12.5f,
                UiKit.TEXT_PRIMARY, true), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        backupHeader.addView(UiKit.accentBadge(this, "SHA-256"));
        backupCard.addView(backupHeader, UiKit.matchWrap());
        backupCard.addView(UiKit.label(this,
                "Somente as chaves emitidas são exportadas; chaves livres não saem do cofre.",
                9.5f, UiKit.TEXT_MUTED, false), UiKit.matchWrapTop(this, 3));
        settingsBatchInfoTv = UiKit.label(this, "", 9.5f,
                UiKit.TEXT_SECONDARY, false);
        settingsBatchInfoTv.setLineSpacing(UiKit.dp(this, 1), 1f);
        settingsBatchInfoTv.setMaxLines(3);
        settingsBatchInfoTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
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

        LinearLayout securityCard = UiKit.card(this, 12);
        body.addView(securityCard, UiKit.matchWrapTop(this, 10));
        securityCard.addView(UiKit.label(this, "Segurança", 12.5f,
                UiKit.TEXT_PRIMARY, true));
        securityCard.addView(settingsActionRow("Alterar PIN de acesso",
                "Use de 4 a 6 dígitos", false, new View.OnClickListener() {
                    @Override public void onClick(View view) { showChangePinDialog(); }
                }), UiKit.matchWrapTop(this, 8));

        secureCheck = new ToggleControl("Bloquear capturas de tela");
        secureCheck.setOnToggleListener(new ToggleListener() {
            @Override public void onChanged(boolean checked) {
                if (vault.secureScreen != checked) {
                    vault.secureScreen = checked;
                    applySecureFlag();
                    persistVault();
                }
            }
        });
        securityCard.addView(settingsToggleRow("Bloquear capturas (FLAG_SECURE)",
                "Recomendado", secureCheck), UiKit.matchWrapTop(this, 8));

        waTplCheck = new ToggleControl("Mensagem pronta no WhatsApp");
        waTplCheck.setOnToggleListener(new ToggleListener() {
            @Override public void onChanged(boolean checked) {
                if (vault.whatsappTemplate != checked) {
                    vault.whatsappTemplate = checked;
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
                }), UiKit.matchWrapTop(this, 10));

        TextView version = UiKit.label(this,
                "WAS Keygen v1.2.1 • online + offline • sem token embutido",
                9.5f, UiKit.TEXT_MUTED, false);
        version.setGravity(Gravity.CENTER);
        body.addView(version, UiKit.matchWrapTop(this, 10));
        return scroll;
    }

    private LinearLayout settingsActionRow(String title, String subtitle, boolean danger,
            View.OnClickListener listener) {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setContentDescription(title + ". " + subtitle);
        row.setClickable(true);
        row.setFocusable(true);
        if (danger) {
            row.setBackground(UiKit.rippleBox(this, UiKit.DANGER_BG,
                    UiKit.DANGER_BORDER, 1, 16, false));
            row.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 9),
                    UiKit.dp(this, 10), UiKit.dp(this, 9));
            row.setMinimumHeight(UiKit.dp(this, 48));
            outer = row;
        } else {
            View divider = new View(this);
            divider.setBackgroundColor(Color.parseColor("#b32a2b2b"));
            outer.addView(divider, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 1)));
            row.setBackground(UiKit.rippleBox(this, Color.TRANSPARENT,
                    0, 0, 10, false));
            row.setPadding(UiKit.dp(this, 3), UiKit.dp(this, 5),
                    UiKit.dp(this, 3), UiKit.dp(this, 5));
            row.setMinimumHeight(UiKit.dp(this, 42));
            outer.addView(row, UiKit.matchWrap());
        }

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = UiKit.label(this, title, 11f,
                danger ? UiKit.DANGER_TEXT : UiKit.TEXT_PRIMARY, true);
        titleView.setMaxLines(2);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(titleView);
        TextView subtitleView = UiKit.label(this, subtitle, 9.5f,
                UiKit.TEXT_MUTED, false);
        subtitleView.setMaxLines(2);
        subtitleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(subtitleView, UiKit.matchWrapTop(this, 1));
        row.addView(labels, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView arrow = UiKit.label(this, "›", 18f,
                danger ? UiKit.DANGER_TEXT : UiKit.TEXT_MUTED, false);
        arrow.setGravity(Gravity.CENTER);
        row.addView(arrow, new LinearLayout.LayoutParams(
                UiKit.dp(this, 20), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setOnClickListener(listener);
        return outer;
    }

    private LinearLayout settingsToggleRow(String title, String subtitle, ToggleControl toggle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(UiKit.dp(this, 3), UiKit.dp(this, 4),
                UiKit.dp(this, 3), UiKit.dp(this, 4));

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = UiKit.label(this, title, 10.5f,
                UiKit.TEXT_PRIMARY, true);
        titleView.setMaxLines(2);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(titleView);
        TextView subtitleView = UiKit.label(this, subtitle, 9.5f,
                UiKit.TEXT_MUTED, false);
        subtitleView.setMaxLines(2);
        subtitleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(subtitleView, UiKit.matchWrapTop(this, 1));
        row.addView(labels, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(toggle, new LinearLayout.LayoutParams(
                UiKit.dp(this, 36), UiKit.dp(this, 20)));
        return row;
    }

    private interface ToggleListener { void onChanged(boolean checked); }

    private final class ToggleControl extends FrameLayout {
        private boolean checked;
        private ToggleListener listener;
        private final View thumb;

        ToggleControl(String description) {
            super(MainActivity.this);
            setContentDescription(description);
            setClickable(true);
            setFocusable(true);
            thumb = new View(MainActivity.this);
            addView(thumb, new FrameLayout.LayoutParams(
                    UiKit.dp(MainActivity.this, 16), UiKit.dp(MainActivity.this, 16),
                    Gravity.LEFT | Gravity.CENTER_VERTICAL));
            setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    setChecked(!checked);
                    if (listener != null) listener.onChanged(checked);
                }
            });
            updateVisuals();
        }

        void setOnToggleListener(ToggleListener next) { listener = next; }

        void setChecked(boolean value) {
            checked = value;
            updateVisuals();
        }

        private void updateVisuals() {
            setBackground(UiKit.box(MainActivity.this,
                    checked ? UiKit.ACCENT : UiKit.BORDER, 0, 0, 99));
            thumb.setBackground(UiKit.box(MainActivity.this,
                    checked ? UiKit.ON_ACCENT : UiKit.TEXT_MUTED, 0, 0, 99));
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                    UiKit.dp(MainActivity.this, 16), UiKit.dp(MainActivity.this, 16),
                    Gravity.LEFT | Gravity.CENTER_VERTICAL);
            params.leftMargin = UiKit.dp(MainActivity.this, checked ? 18 : 2);
            thumb.setLayoutParams(params);
            setContentDescription(getContentDescription().toString()
                    .replace(", ligado", "").replace(", desligado", "")
                    + (checked ? ", ligado" : ", desligado"));
        }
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
        RadioButton[] orderOptions = {rbRev, rbFwd, rbUp, rbDown};
        for (RadioButton option : orderOptions) {
            RadioGroup.LayoutParams optionParams = new RadioGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            optionParams.topMargin = UiKit.dp(this, 6);
            rg.addView(option, optionParams);
        }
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

        showStyledDialog(new AlertDialog.Builder(this)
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
                .setNegativeButton("Cancelar", null));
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

        showStyledDialog(new AlertDialog.Builder(this)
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
                .setNegativeButton("Cancelar", null));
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

        showStyledDialog(new AlertDialog.Builder(this)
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
                .setNegativeButton("Cancelar", null));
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

        showStyledDialog(new AlertDialog.Builder(this)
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
                .setNegativeButton("Cancelar", null));
    }

    private EditText makePinEdit(String hint) {
        EditText et = UiKit.input(this, hint);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(PinStore.MAX_PIN_LENGTH)});
        return et;
    }

    private void confirmWipe() {
        AlertDialog wipeDialog = showStyledDialog(new AlertDialog.Builder(this)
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
                .setNegativeButton("Cancelar", null));
        Button wipeButton = wipeDialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (wipeButton != null) {
            wipeButton.setTextColor(UiKit.DANGER_TEXT);
            wipeButton.setBackground(UiKit.dangerButton(this, "Apagar", 38).getBackground());
        }
    }

    private FrameLayout dialogPad(View child) {
        FrameLayout fl = new FrameLayout(this);
        int h = UiKit.dp(this, 18);
        int v = UiKit.dp(this, 10);
        fl.setPadding(h, v, h, v);
        fl.addView(child, UiKit.matchWrap());
        return fl;
    }

    private void presentDialog(AlertDialog dialog) {
        dialog.show();
        styleDialog(dialog);
    }

    private AlertDialog showStyledDialog(AlertDialog.Builder builder) {
        AlertDialog dialog = builder.create();
        presentDialog(dialog);
        return dialog;
    }

    private void styleDialog(AlertDialog dialog) {
        ListView dialogList = dialog.getListView();
        if (dialogList != null) dialogList.setVerticalScrollBarEnabled(false);
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            int available = getResources().getDisplayMetrics().widthPixels - UiKit.dp(this, 32);
            int width = Math.max(UiKit.dp(this, 240), Math.min(UiKit.dp(this, 420), available));
            window.setBackgroundDrawableResource(R.drawable.dialog_bg);
            window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
            window.setDimAmount(0.68f);
        }
        styleDialogButton(dialog.getButton(AlertDialog.BUTTON_POSITIVE), true);
        styleDialogButton(dialog.getButton(AlertDialog.BUTTON_NEGATIVE), false);
        styleDialogButton(dialog.getButton(AlertDialog.BUTTON_NEUTRAL), false);
    }

    private void styleDialogButton(Button button, boolean primary) {
        if (button == null) return;
        button.setAllCaps(false);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(primary ? UiKit.ON_ACCENT : UiKit.TEXT_PRIMARY);
        button.setBackground(primary
                ? UiKit.primaryButton(this, "", 38).getBackground()
                : UiKit.secondaryButton(this, "", 38).getBackground());
        button.setMinWidth(0);
        button.setMinimumWidth(UiKit.dp(this, 72));
        button.setMinHeight(UiKit.dp(this, 36));
        button.setMinimumHeight(UiKit.dp(this, 36));
        button.setPadding(UiKit.dp(this, 12), 0, UiKit.dp(this, 12), 0);
        button.setGravity(Gravity.CENTER);
        button.setStateListAnimator(null);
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
        showStyledDialog(new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message == null ? "Erro inesperado." : message)
                .setPositiveButton("OK", null));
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
