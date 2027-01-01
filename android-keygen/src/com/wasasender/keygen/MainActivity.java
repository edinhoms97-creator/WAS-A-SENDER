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
    private String lastOnlineProductCode;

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
    private TextView onlineLastBadgeTv;
    private TextView onlineSelectedPlanTv;
    private TextView onlineLastEmptyTitleTv;
    private ImageView onlineLastEmptyIcon;
    private TextView onlineLastKeyTv;
    private LinearLayout onlineLastActions;
    private final LinearLayout[] onlinePlanRows = new LinearLayout[5];
    private final TextView[] onlinePlanBadges = new TextView[5];
    private final TextView[] onlinePlanCodes = new TextView[5];
    private final LinearLayout[] onlineProductRows = new LinearLayout[2];
    private final TextView[] onlineProductLabels = new TextView[2];
    private final TextView[] onlineProductCodes = new TextView[2];
    private Button onlineAuthorizeButton;
    private Button onlineRevokeButton;
    private String selectedOnlineProductCode = "was";
    private int selectedOnlinePlan = 1;
    private int pendingImportMode = VaultModel.MODE_REVERSE;
    private int pendingImportStart = 1001;

    // Aba Gerar
    private ScrollView generateView;
    private LinearLayout offlineHomeView;
    private LinearLayout onlineHomeModeView;
    private final Button[] homeModeButtons = new Button[2];
    private int homeEmissionMode = 0;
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
    private TextView chartCountTv;
    private LinearLayout chartInfoRow;
    private TextView chartAxisStartTv;
    private TextView chartAxisEndTv;
    private TextView chartTrendTv;
    private TextView chartHintTv;
    private LinearLayout chartLabelsRow;
    private final TextView[] chartRangeButtons = new TextView[4];
    private ChartData chartData;
    private int chartSelectedIndex = 0;
    private int chartRange = 2;

    // Aba Historico
    private LinearLayout historyView;
    private EditText historySearchEt;
    private TextView historyCountTv;
    private TextView historySummaryTv;
    private TextView historyEmptyTitleTv;
    private TextView historyEmptyTv;
    private LinearLayout historyEmptyView;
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
        lastOnlineProductCode = null;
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

    private LinearLayout buildBrandHeader(boolean showLockAction) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        float screenWidthDp = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
        boolean compact = screenWidthDp <= 340f;
        int headerSide = UiKit.dp(this, compact ? 14 : 22);
        header.setPadding(headerSide, UiKit.dp(this, 18),
                headerSide, UiKit.dp(this, 17));

        FrameLayout mark = new FrameLayout(this);
        mark.setBackground(UiKit.box(this, UiKit.BG_CARD, UiKit.BORDER_STRONG, 1, 12));
        ImageView keyIcon = new ImageView(this);
        keyIcon.setImageResource(R.drawable.ic_key);
        keyIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        keyIcon.setColorFilter(UiKit.TEXT_PRIMARY, PorterDuff.Mode.SRC_IN);
        int markSize = UiKit.dp(this, compact ? 36 : 39);
        int markIconSize = UiKit.dp(this, compact ? 21 : 23);
        mark.addView(keyIcon, new FrameLayout.LayoutParams(
                markIconSize, markIconSize, Gravity.CENTER));
        header.addView(mark, new LinearLayout.LayoutParams(markSize, markSize));
        header.addView(UiKit.spacer(this, compact ? 8 : 11, 1));

        LinearLayout brandText = new LinearLayout(this);
        brandText.setOrientation(LinearLayout.VERTICAL);
        TextView title = UiKit.label(this, "WAS Keygen", 17f, UiKit.TEXT_PRIMARY, true);
        title.setSingleLine(true);
        title.setLetterSpacing(-0.025f);
        brandText.addView(title);
        TextView subtitle = UiKit.label(this, "CONTROLE DE LICENÇAS", 10f,
                UiKit.TEXT_MUTED, false);
        subtitle.setSingleLine(true);
        subtitle.setLetterSpacing(0.11f);
        brandText.addView(subtitle, UiKit.matchWrapTop(this, 3));
        header.addView(brandText, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (showLockAction) {
            Button lockAction = new Button(this);
            lockAction.setText("Bloquear");
            lockAction.setAllCaps(false);
            lockAction.setTextSize(TypedValue.COMPLEX_UNIT_SP, compact ? 10f : 11f);
            lockAction.setTextColor(UiKit.TEXT_PRIMARY);
            lockAction.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
            lockAction.setGravity(Gravity.CENTER);
            lockAction.setIncludeFontPadding(false);
            lockAction.setMinWidth(0);
            lockAction.setMinimumWidth(0);
            lockAction.setStateListAnimator(null);
            int lockPad = UiKit.dp(this, compact ? 7 : 10);
            lockAction.setPadding(lockPad, 0, lockPad, 0);
            lockAction.setCompoundDrawablePadding(UiKit.dp(this, compact ? 4 : 6));
            Drawable lockIcon = getDrawable(R.drawable.ic_lock).mutate();
            int lockIconSize = UiKit.dp(this, compact ? 13 : 14);
            lockIcon.setBounds(0, 0, lockIconSize, lockIconSize);
            lockIcon.setColorFilter(UiKit.TEXT_SECONDARY, PorterDuff.Mode.SRC_IN);
            lockAction.setCompoundDrawablesRelative(lockIcon, null, null, null);
            lockAction.setBackground(UiKit.rippleBox(this, Color.TRANSPARENT,
                    UiKit.BORDER_STRONG, 1, 9, false));
            lockAction.setContentDescription("Bloquear cofre");
            lockAction.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { showLocked(); }
            });
            header.addView(lockAction, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(this, 36)));
        }
        return header;
    }

    private View headerDivider() {
        View divider = new View(this);
        divider.setBackgroundColor(UiKit.BORDER);
        return divider;
    }

    private LinearLayout buildLockView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(UiKit.screenBackground(this));
        root.addView(buildBrandHeader(false), UiKit.matchWrap());
        root.addView(headerDivider(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 1)));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(scroll, scrollParams);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER);
        int horizontal = UiKit.dp(this, 20);
        body.setPadding(horizontal, UiKit.dp(this, 12), horizontal, UiKit.dp(this, 16));
        scroll.addView(body, UiKit.matchWrap());

        LinearLayout pinPage = new LinearLayout(this);
        pinPage.setOrientation(LinearLayout.VERTICAL);
        pinPage.setGravity(Gravity.CENTER_HORIZONTAL);
        float density = getResources().getDisplayMetrics().density;
        int availableWidth = getResources().getDisplayMetrics().widthPixels - UiKit.dp(this, 40);
        int pageWidth = Math.max(UiKit.dp(this, 1), Math.min(UiKit.dp(this, 310), availableWidth));
        body.addView(pinPage, new LinearLayout.LayoutParams(pageWidth,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout pinIcon = new FrameLayout(this);
        pinIcon.setBackground(UiKit.box(this, UiKit.BG_CARD, UiKit.BORDER_STRONG, 1, 20));
        ImageView lockIcon = new ImageView(this);
        lockIcon.setImageResource(R.drawable.ic_lock);
        lockIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        lockIcon.setColorFilter(UiKit.TEXT_SECONDARY, PorterDuff.Mode.SRC_IN);
        pinIcon.addView(lockIcon, new FrameLayout.LayoutParams(
                UiKit.dp(this, 27), UiKit.dp(this, 27), Gravity.CENTER));
        pinPage.addView(pinIcon, new LinearLayout.LayoutParams(
                UiKit.dp(this, 64), UiKit.dp(this, 64)));

        TextView eyebrow = UiKit.label(this, "SEU ACESSO, PROTEGIDO", 10f,
                UiKit.TEXT_MUTED, false);
        eyebrow.setGravity(Gravity.CENTER);
        eyebrow.setLetterSpacing(0.14f);
        pinPage.addView(eyebrow, UiKit.matchWrapTop(this, 20));

        TextView title = UiKit.label(this, "Desbloquear cofre", 25f,
                UiKit.TEXT_PRIMARY, true);
        title.setGravity(Gravity.CENTER);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setLetterSpacing(-0.035f);
        pinPage.addView(title, UiKit.matchWrapTop(this, 8));

        TextView prompt = UiKit.label(this,
                "Digite seu PIN para acessar suas licenças.", 12f,
                UiKit.TEXT_MUTED, false);
        prompt.setGravity(Gravity.CENTER);
        prompt.setMaxLines(2);
        prompt.setEllipsize(android.text.TextUtils.TruncateAt.END);
        pinPage.addView(prompt, UiKit.matchWrapTop(this, 6));

        dotsRow = new LinearLayout(this);
        dotsRow.setOrientation(LinearLayout.HORIZONTAL);
        dotsRow.setGravity(Gravity.CENTER);
        pinPage.addView(dotsRow, UiKit.matchWrapTop(this, 22));

        lockStatusTv = UiKit.label(this, " ", 10f, UiKit.TEXT_MUTED, false);
        lockStatusTv.setGravity(Gravity.CENTER);
        lockStatusTv.setMaxLines(2);
        lockStatusTv.setMinHeight(UiKit.dp(this, 18));
        lockStatusTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        pinPage.addView(lockStatusTv, UiKit.matchWrapTop(this, 4));

        float screenHeightDp = getResources().getDisplayMetrics().heightPixels / density;
        boolean compact = screenHeightDp <= 620f;
        final int keyHeight = UiKit.dp(this, compact ? 43 : 53);
        final int keyGap = UiKit.dp(this, compact ? 6 : 9);
        String[][] rows = new String[][] {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"", "0", PIN_BACKSPACE}
        };
        LinearLayout keypad = new LinearLayout(this);
        keypad.setOrientation(LinearLayout.VERTICAL);
        keypad.setClipChildren(false);
        LinearLayout.LayoutParams keypadParams = UiKit.matchWrapTop(this, compact ? 14 : 22);
        pinPage.addView(keypad, keypadParams);

        for (int rowIndex = 0; rowIndex < rows.length; rowIndex++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams rowParams = UiKit.matchWrap();
            if (rowIndex > 0) rowParams.topMargin = keyGap;
            keypad.addView(row, rowParams);
            for (int column = 0; column < 3; column++) {
                final String key = rows[rowIndex][column];
                LinearLayout.LayoutParams keyParams = new LinearLayout.LayoutParams(0,
                        keyHeight, 1f);
                if (column > 0) keyParams.leftMargin = keyGap;
                if (key.isEmpty()) {
                    View spacer = new View(this);
                    spacer.setVisibility(View.INVISIBLE);
                    spacer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    row.addView(spacer, keyParams);
                    continue;
                }
                if (PIN_BACKSPACE.equals(key)) {
                    FrameLayout deleteButton = new FrameLayout(this);
                    deleteButton.setBackground(UiKit.rippleBox(this, UiKit.BG_CARD,
                            UiKit.BORDER, 1, 12, false));
                    deleteButton.setClickable(true);
                    deleteButton.setFocusable(true);
                    deleteButton.setContentDescription("Apagar último dígito");
                    ImageView deleteIcon = new ImageView(this);
                    deleteIcon.setImageResource(R.drawable.ic_backspace);
                    deleteIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    deleteIcon.setColorFilter(UiKit.TEXT_SECONDARY, PorterDuff.Mode.SRC_IN);
                    deleteButton.addView(deleteIcon, new FrameLayout.LayoutParams(
                            UiKit.dp(this, 22), UiKit.dp(this, 22), Gravity.CENTER));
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
                keyButton.setIncludeFontPadding(false);
                keyButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 23f);
                keyButton.setTextColor(UiKit.TEXT_PRIMARY);
                keyButton.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
                keyButton.setBackground(UiKit.rippleBox(this, UiKit.BG_CARD,
                        UiKit.BORDER, 1, 12, false));
                keyButton.setGravity(Gravity.CENTER);
                keyButton.setContentDescription("PIN " + key);
                keyButton.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) { onPinKey(key); }
                });
                row.addView(keyButton, keyParams);
            }
        }
        return root;
    }

    private void rebuildPinDots() {
        dotsRow.removeAllViews();
        int len = Math.max(PinStore.MIN_PIN_LENGTH, Math.min(PinStore.MAX_PIN_LENGTH, pinRecord.length));
        int sz = UiKit.dp(this, 10);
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
        root.addView(buildBrandHeader(true), UiKit.matchWrap());
        root.addView(headerDivider(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 1)));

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

        root.addView(headerDivider(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 1)));
        tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setGravity(Gravity.CENTER);
        tabBar.setBackground(UiKit.navContainerBackground(this));
        float screenWidthDp = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
        boolean compactNavigation = screenWidthDp <= 340f;
        int navSidePadding = UiKit.dp(this, compactNavigation ? 7 : 12);
        tabBar.setPadding(navSidePadding, UiKit.dp(this, 6),
                navSidePadding, UiKit.dp(this, 6));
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
            button.setText(tabLabels[i]);
            button.setAllCaps(false);
            button.setSingleLine(true);
            button.setEllipsize(android.text.TextUtils.TruncateAt.END);
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setMinHeight(0);
            button.setMinimumHeight(0);
            button.setStateListAnimator(null);
            button.setTextSize(TypedValue.COMPLEX_UNIT_SP, compactNavigation ? 8.5f : 10f);
            button.setTypeface(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL);
            button.setTextColor(selected ? UiKit.TEXT_PRIMARY : UiKit.TEXT_MUTED);
            button.setGravity(Gravity.CENTER);
            button.setIncludeFontPadding(false);
            button.setPadding(UiKit.dp(this, 2), UiKit.dp(this, 3),
                    UiKit.dp(this, 2), UiKit.dp(this, 2));
            button.setCompoundDrawablePadding(UiKit.dp(this, compactNavigation ? 3 : 4));
            Drawable icon = getDrawable(tabIcons[i]).mutate();
            int navIconSize = UiKit.dp(this, compactNavigation ? 18 : 20);
            icon.setBounds(0, 0, navIconSize, navIconSize);
            icon.setColorFilter(selected ? UiKit.TEXT_PRIMARY : UiKit.TEXT_MUTED,
                    PorterDuff.Mode.SRC_IN);
            button.setCompoundDrawablesRelative(null, icon, null, null);
            button.setBackground(selected
                    ? UiKit.navSelectedBackground(this) : UiKit.navIdleBackground(this));
            button.setContentDescription(tabLabels[i]);
            button.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { selectTab(index); }
            });
            LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(
                    0, UiKit.dp(this, 50), 1f);
            if (i > 0) buttonParams.leftMargin = UiKit.dp(this, compactNavigation ? 3 : 5);
            tabButtons[i] = button;
            tabBar.addView(button, buttonParams);
        }
        LinearLayout.LayoutParams navParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 62));
        root.addView(tabBar, navParams);
        return root;
    }

    private FrameLayout iconActionButton(int iconRes, String description,
            View.OnClickListener listener) {
        FrameLayout button = new FrameLayout(this);
        button.setBackground(UiKit.rippleBox(this, UiKit.BG_CARD, UiKit.BORDER, 1, 9, false));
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
            button.setText(labels[i]);
            button.setTextColor(sel ? UiKit.TEXT_PRIMARY : UiKit.TEXT_MUTED);
            button.setTypeface(Typeface.DEFAULT, sel ? Typeface.BOLD : Typeface.NORMAL);
            button.setMinimumWidth(0);
            button.setPadding(UiKit.dp(this, 2), UiKit.dp(this, 3),
                    UiKit.dp(this, 2), UiKit.dp(this, 2));
            button.setBackground(sel
                    ? UiKit.navSelectedBackground(this) : UiKit.navIdleBackground(this));
            button.setCompoundDrawablePadding(UiKit.dp(this, 4));
            Drawable icon = button.getCompoundDrawablesRelative()[1];
            if (icon != null) {
                icon.mutate().setColorFilter(sel ? UiKit.TEXT_PRIMARY : UiKit.TEXT_MUTED,
                        PorterDuff.Mode.SRC_IN);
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
        securityIcon.setBackground(UiKit.box(this, UiKit.BG_CARD,
                UiKit.BORDER_STRONG, 1, 12));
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
                    checked ? UiKit.BG_CARD : UiKit.BG_INPUT,
                    checked ? UiKit.ACCENT : UiKit.BORDER,
                    1, 9, false));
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
                "WAS A SENDER ou Macrodiv · planos T7, M1, M3, M6 e M12 via Supabase HTTPS.",
                10f, UiKit.TEXT_SECONDARY, false);
        description.setGravity(Gravity.CENTER);
        description.setLineSpacing(UiKit.dp(this, 1), 1f);
        description.setMaxLines(3);
        description.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(description, UiKit.matchWrapTop(this, 8));
        Button issueOnline = UiKit.primaryButton(this, "Escolher produto e plano", 32);
        issueOnline.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        issueOnline.setPadding(UiKit.dp(this, 16), 0, UiKit.dp(this, 16), 0);
        issueOnline.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { selectTab(TAB_ONLINE); }
        });
        LinearLayout.LayoutParams buttonParams = UiKit.matchWrapTop(this, 8);
        card.addView(issueOnline, buttonParams);
        card.addView(UiKit.label(this,
                "O token administrativo é solicitado a cada emissão e não é salvo no aparelho.",
                9.5f, UiKit.TEXT_MUTED, false), UiKit.matchWrapTop(this, 6));
        return card;
    }

    private ScrollView buildOnlineView() {
        float screenWidthDp = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
        boolean compactPlans = screenWidthDp <= 340f;
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setBackgroundColor(Color.TRANSPARENT);
        scroll.setClipToPadding(false);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int padding = UiKit.dp(this, 20);
        body.setPadding(padding, UiKit.dp(this, 22), padding, UiKit.dp(this, 26));
        scroll.addView(body, UiKit.matchWrap());

        TextView eyebrow = UiKit.label(this, "EMISSÃO SEGURA", 10f,
                UiKit.TEXT_MUTED, false);
        eyebrow.setLetterSpacing(0.16f);
        body.addView(eyebrow, UiKit.matchWrap());
        TextView title = UiKit.label(this, "Licenças Online", 27f,
                UiKit.TEXT_PRIMARY, true);
        title.setLetterSpacing(-0.04f);
        body.addView(title, UiKit.matchWrapTop(this, 8));
        TextView subtitle = UiKit.label(this,
                "Escolha o plano. Emita com segurança.", 12f,
                UiKit.TEXT_MUTED, false);
        body.addView(subtitle, UiKit.matchWrapTop(this, 3));

        LinearLayout endpointCard = UiKit.card(this, 18);
        body.addView(endpointCard, UiKit.matchWrapTop(this, 18));
        LinearLayout endpointHeader = new LinearLayout(this);
        endpointHeader.setOrientation(LinearLayout.HORIZONTAL);
        endpointHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView endpointTitle = UiKit.label(this, "Conexão Supabase", 15f,
                UiKit.TEXT_PRIMARY, true);
        endpointHeader.addView(endpointTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        endpointHeader.addView(UiKit.accentBadge(this, "HTTPS"));
        endpointCard.addView(endpointHeader, UiKit.matchWrap());

        TextView endpointLabel = UiKit.label(this, "Endpoint do serviço de emissão", 11f,
                UiKit.TEXT_MUTED, false);
        endpointCard.addView(endpointLabel, UiKit.matchWrapTop(this, 13));
        TextView endpointPath = UiKit.label(this, "/functions/v1/license-admin", 11f,
                UiKit.TEXT_SECONDARY, false);
        endpointPath.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
        endpointPath.setLineSpacing(UiKit.dp(this, 1), 1f);
        endpointPath.setPadding(UiKit.dp(this, 11), UiKit.dp(this, 10),
                UiKit.dp(this, 11), UiKit.dp(this, 10));
        endpointPath.setBackground(UiKit.box(this, UiKit.BG_INPUT,
                UiKit.BORDER, 1, 8));
        endpointCard.addView(endpointPath, UiKit.matchWrapTop(this, 7));

        LinearLayout notice = new LinearLayout(this);
        notice.setOrientation(LinearLayout.HORIZONTAL);
        notice.setGravity(Gravity.TOP);
        notice.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 11),
                UiKit.dp(this, 12), UiKit.dp(this, 11));
        notice.setBackground(UiKit.box(this, UiKit.BG_CARD, UiKit.BORDER, 1, 9));
        ImageView shield = new ImageView(this);
        shield.setImageResource(R.drawable.ic_shield);
        shield.setScaleType(ImageView.ScaleType.FIT_CENTER);
        shield.setColorFilter(UiKit.TEXT_SECONDARY, PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams shieldParams = new LinearLayout.LayoutParams(
                UiKit.dp(this, 16), UiKit.dp(this, 16));
        shieldParams.topMargin = UiKit.dp(this, 1);
        notice.addView(shield, shieldParams);
        TextView tokenCopy = UiKit.label(this,
                "Token efêmero: solicitado a cada emissão ou revogação, usado somente durante a sessão e nunca salvo no aparelho.",
                11f, UiKit.TEXT_MUTED, false);
        tokenCopy.setLineSpacing(UiKit.dp(this, 2), 1f);
        LinearLayout.LayoutParams tokenCopyParams = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tokenCopyParams.leftMargin = UiKit.dp(this, 10);
        notice.addView(tokenCopy, tokenCopyParams);
        endpointCard.addView(notice, UiKit.matchWrapTop(this, 13));

        LinearLayout plansCard = UiKit.card(this, compactPlans ? 12 : 18);
        body.addView(plansCard, UiKit.matchWrapTop(this, 14));
        LinearLayout plansHeader = new LinearLayout(this);
        plansHeader.setOrientation(LinearLayout.HORIZONTAL);
        plansHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView plansTitle = UiKit.label(this, "Plano da licença", 15f,
                UiKit.TEXT_PRIMARY, true);
        plansHeader.addView(plansTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        onlineSelectedPlanTv = UiKit.accentBadge(this,
                OnlineLicensePlans.labelAt(selectedOnlinePlan).toUpperCase(Locale.US));
        plansHeader.addView(onlineSelectedPlanTv);
        plansCard.addView(plansHeader, UiKit.matchWrap());

        TextView productCaption = UiKit.label(this, "Produto", 11f,
                UiKit.TEXT_SECONDARY, true);
        plansCard.addView(productCaption, UiKit.matchWrapTop(this, 13));
        LinearLayout productsRow = new LinearLayout(this);
        productsRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < OnlineLicensePlans.productCount(); i++) {
            final String productCode = OnlineLicensePlans.productCodeAt(i);
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 6),
                    UiKit.dp(this, 6), UiKit.dp(this, 6));
            tile.setClickable(true);
            tile.setFocusable(true);
            tile.setContentDescription("Produto " + OnlineLicensePlans.productLabelAt(i)
                    + ", product_code " + productCode);
            TextView name = UiKit.label(this,
                    OnlineLicensePlans.productLabelAt(i).toUpperCase(Locale.US),
                    compactPlans ? 9.5f : 10.5f, UiKit.TEXT_PRIMARY, true);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            name.setGravity(Gravity.CENTER);
            TextView code = UiKit.label(this, "product_code=" + productCode,
                    compactPlans ? 8f : 8.5f, UiKit.TEXT_MUTED, false);
            code.setSingleLine(true);
            code.setEllipsize(android.text.TextUtils.TruncateAt.END);
            code.setGravity(Gravity.CENTER);
            tile.addView(name);
            tile.addView(code, UiKit.matchWrapTop(this, 4));
            onlineProductRows[i] = tile;
            onlineProductLabels[i] = name;
            onlineProductCodes[i] = code;
            tile.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    selectedOnlineProductCode = productCode;
                    refreshOnlinePlanStyles();
                }
            });
            LinearLayout.LayoutParams productParams = new LinearLayout.LayoutParams(0,
                    UiKit.dp(this, compactPlans ? 52 : 56), 1f);
            if (i > 0) productParams.leftMargin = UiKit.dp(this, 8);
            productsRow.addView(tile, productParams);
        }
        plansCard.addView(productsRow, UiKit.matchWrapTop(this, 8));

        LinearLayout plansRow = new LinearLayout(this);
        plansRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] planDetails = {"7 dias", "1 mês", "3 meses", "6 meses", "12 meses"};
        for (int i = 0; i < OnlineLicensePlans.count(); i++) {
            final int planIndex = i;
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(UiKit.dp(this, 2), UiKit.dp(this, 7),
                    UiKit.dp(this, 2), UiKit.dp(this, 7));
            tile.setClickable(true);
            tile.setFocusable(true);
            tile.setContentDescription("Plano " + OnlineLicensePlans.labelAt(i)
                    + ", " + planDetails[i]);
            TextView planLabel = UiKit.label(this, OnlineLicensePlans.labelAt(i),
                    compactPlans ? 9.5f : 10.5f, UiKit.TEXT_PRIMARY, true);
            planLabel.setSingleLine(true);
            planLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
            planLabel.setGravity(Gravity.CENTER);
            TextView detailLabel = UiKit.label(this, planDetails[i],
                    compactPlans ? 8f : 8.5f,
                    UiKit.TEXT_MUTED, false);
            detailLabel.setSingleLine(true);
            detailLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
            detailLabel.setGravity(Gravity.CENTER);
            tile.addView(planLabel);
            tile.addView(detailLabel, UiKit.matchWrapTop(this, 5));
            onlinePlanRows[i] = tile;
            onlinePlanBadges[i] = planLabel;
            onlinePlanCodes[i] = detailLabel;
            tile.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    selectedOnlinePlan = planIndex;
                    refreshOnlinePlanStyles();
                }
            });
            LinearLayout.LayoutParams planParams = new LinearLayout.LayoutParams(0,
                    UiKit.dp(this, compactPlans ? 60 : 62), 1f);
            if (i > 0) planParams.leftMargin = UiKit.dp(this, compactPlans ? 3 : 5);
            plansRow.addView(tile, planParams);
        }
        plansCard.addView(plansRow, UiKit.matchWrapTop(this, 15));
        onlineAuthorizeButton = UiKit.primaryButton(this, "Emitir licença online", 43);
        onlineAuthorizeButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                showOnlineLicenseDialog(selectedOnlinePlan);
            }
        });
        plansCard.addView(onlineAuthorizeButton, UiKit.matchWrapTop(this, 14));
        onlineRevokeButton = UiKit.dangerButton(this, "Revogar licença online", 42);
        onlineRevokeButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                showOnlineRevokeDialog();
            }
        });
        plansCard.addView(onlineRevokeButton, UiKit.matchWrapTop(this, 8));
        TextView authorizeHint = UiKit.label(this,
                "Validade desde a primeira ativação. A revogação fica restrita ao product_code escolhido.", 10f,
                UiKit.TEXT_MUTED, false);
        authorizeHint.setLineSpacing(UiKit.dp(this, 1), 1f);
        plansCard.addView(authorizeHint, UiKit.matchWrapTop(this, 9));
        refreshOnlinePlanStyles();

        LinearLayout lastCard = UiKit.card(this, 18);
        body.addView(lastCard, UiKit.matchWrapTop(this, 14));
        LinearLayout lastHeader = new LinearLayout(this);
        lastHeader.setOrientation(LinearLayout.HORIZONTAL);
        lastHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView lastTitle = UiKit.label(this, "Última licença da sessão", 15f,
                UiKit.TEXT_PRIMARY, true);
        lastTitle.setSingleLine(true);
        lastTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        lastHeader.addView(lastTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        onlineLastBadgeTv = UiKit.accentBadge(this, "SESSÃO");
        lastHeader.addView(onlineLastBadgeTv);
        lastCard.addView(lastHeader, UiKit.matchWrap());

        onlineLastEmptyIcon = new ImageView(this);
        onlineLastEmptyIcon.setImageResource(R.drawable.ic_key);
        onlineLastEmptyIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        onlineLastEmptyIcon.setColorFilter(UiKit.TEXT_SECONDARY, PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams emptyIconParams = new LinearLayout.LayoutParams(
                UiKit.dp(this, 26), UiKit.dp(this, 26));
        emptyIconParams.gravity = Gravity.CENTER_HORIZONTAL;
        emptyIconParams.topMargin = UiKit.dp(this, 17);
        lastCard.addView(onlineLastEmptyIcon, emptyIconParams);
        onlineLastEmptyTitleTv = UiKit.label(this, "Nenhuma licença emitida", 13f,
                UiKit.TEXT_PRIMARY, true);
        onlineLastEmptyTitleTv.setGravity(Gravity.CENTER);
        lastCard.addView(onlineLastEmptyTitleTv, UiKit.matchWrapTop(this, 10));
        onlineLastStatusTv = UiKit.label(this, "", 11f,
                UiKit.TEXT_MUTED, false);
        onlineLastStatusTv.setGravity(Gravity.CENTER);
        onlineLastStatusTv.setMaxLines(3);
        onlineLastStatusTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        onlineLastStatusTv.setPadding(0, UiKit.dp(this, 5), 0, UiKit.dp(this, 8));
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
                UiKit.BORDER_STRONG, 1, 9));
        onlineLastKeyTv.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 10),
                UiKit.dp(this, 10), UiKit.dp(this, 10));
        lastCard.addView(onlineLastKeyTv, UiKit.matchWrapTop(this, 4));

        onlineLastActions = new LinearLayout(this);
        onlineLastActions.setOrientation(LinearLayout.HORIZONTAL);
        Button copyOnline = UiKit.secondaryButton(this, "Copiar", 40);
        copyOnline.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (onlineLastKeyTv != null) copyKey(onlineLastKeyTv.getText().toString());
            }
        });
        Button shareOnline = UiKit.successButton(this, "WhatsApp", 40);
        shareOnline.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (lastOnlineLicenseKey != null && OnlineLicensePlans.isSupported(lastOnlinePlanCode)
                        && OnlineLicensePlans.isProductSupported(lastOnlineProductCode)) {
                    shareOnlineLicense(lastOnlineLicenseKey, lastOnlineProductCode,
                            lastOnlinePlanCode);
                }
            }
        });
        onlineLastActions.addView(copyOnline, UiKit.weightWrap(1f));
        onlineLastActions.addView(UiKit.spacer(this, 8, 1));
        onlineLastActions.addView(shareOnline, UiKit.weightWrap(1f));
        lastCard.addView(onlineLastActions, UiKit.matchWrapTop(this, 10));
        refreshOnlineSummary();
        return scroll;
    }

    private void refreshOnlinePlanStyles() {
        for (int i = 0; i < onlinePlanRows.length; i++) {
            if (onlinePlanRows[i] == null) continue;
            boolean selected = i == selectedOnlinePlan;
            onlinePlanRows[i].setBackground(selected
                    ? UiKit.box(this, UiKit.ACCENT, UiKit.ACCENT, 0, 9)
                    : UiKit.rippleBox(this, UiKit.BG_INPUT,
                            UiKit.BORDER_STRONG, 1, 9, false));
            onlinePlanBadges[i].setTextColor(selected ? UiKit.ON_ACCENT : UiKit.TEXT_PRIMARY);
            onlinePlanCodes[i].setTextColor(selected ? UiKit.ON_ACCENT : UiKit.TEXT_MUTED);
        }
        for (int i = 0; i < onlineProductRows.length; i++) {
            if (onlineProductRows[i] == null) continue;
            String code = OnlineLicensePlans.productCodeAt(i);
            boolean selected = code.equals(selectedOnlineProductCode);
            onlineProductRows[i].setBackground(selected
                    ? UiKit.box(this, UiKit.ACCENT, UiKit.ACCENT, 0, 9)
                    : UiKit.rippleBox(this, UiKit.BG_INPUT,
                            UiKit.BORDER_STRONG, 1, 9, false));
            onlineProductLabels[i].setTextColor(selected ? UiKit.ON_ACCENT : UiKit.TEXT_PRIMARY);
            onlineProductCodes[i].setTextColor(selected ? UiKit.ON_ACCENT : UiKit.TEXT_MUTED);
        }
        if (onlineSelectedPlanTv != null && selectedOnlinePlan >= 0
                && selectedOnlinePlan < OnlineLicensePlans.count()) {
            onlineSelectedPlanTv.setText(
                    OnlineLicensePlans.labelAt(selectedOnlinePlan).toUpperCase(Locale.US));
        }
        if (OnlineLicensePlans.isProductSupported(selectedOnlineProductCode)) {
            String product = OnlineLicensePlans.productLabelForCode(selectedOnlineProductCode);
            if (onlineAuthorizeButton != null) {
                onlineAuthorizeButton.setText("Emitir licença · " + product);
            }
            if (onlineRevokeButton != null) {
                onlineRevokeButton.setText("Revogar · " + product);
            }
        }
    }

    private void refreshOnlineSummary() {
        refreshOnlinePlanStyles();
        if (onlineLastStatusTv == null || onlineLastKeyTv == null || onlineLastActions == null) return;
        if (lastOnlineLicenseKey == null || !OnlineLicensePlans.isSupported(lastOnlinePlanCode)
                || !OnlineLicensePlans.isProductSupported(lastOnlineProductCode)) {
            onlineLastStatusTv.setText("A última emissão ficará disponível aqui para copiar ou compartilhar.");
            onlineLastStatusTv.setGravity(Gravity.CENTER);
            if (onlineLastEmptyIcon != null) onlineLastEmptyIcon.setVisibility(View.VISIBLE);
            if (onlineLastEmptyTitleTv != null) onlineLastEmptyTitleTv.setVisibility(View.VISIBLE);
            if (onlineLastBadgeTv != null) {
                onlineLastBadgeTv.setText("SESSÃO");
                onlineLastBadgeTv.setTextColor(UiKit.TEXT_SECONDARY);
                onlineLastBadgeTv.setBackground(UiKit.box(this, UiKit.BG_CARD,
                        UiKit.BORDER_STRONG, 1, 5));
            }
            onlineLastKeyTv.setVisibility(View.GONE);
            onlineLastActions.setVisibility(View.GONE);
            return;
        }
        onlineLastStatusTv.setText("product_code=" + lastOnlineProductCode + " • Plano "
                + lastOnlinePlanCode + " (" + planTermForCode(lastOnlinePlanCode)
                + ") • validade desde a primeira ativação");
        onlineLastStatusTv.setGravity(Gravity.LEFT);
        if (onlineLastEmptyIcon != null) onlineLastEmptyIcon.setVisibility(View.GONE);
        if (onlineLastEmptyTitleTv != null) onlineLastEmptyTitleTv.setVisibility(View.GONE);
        if (onlineLastBadgeTv != null) {
            onlineLastBadgeTv.setText("EMITIDA");
            onlineLastBadgeTv.setTextColor(UiKit.SUCCESS);
            onlineLastBadgeTv.setBackground(UiKit.box(this, UiKit.SUCCESS_BG,
                    UiKit.SUCCESS_BORDER, 1, 5));
        }
        onlineLastKeyTv.setText(lastOnlineLicenseKey);
        onlineLastKeyTv.setTag(lastOnlineProductCode + "|" + lastOnlinePlanCode);
        onlineLastKeyTv.setVisibility(View.VISIBLE);
        onlineLastActions.setVisibility(View.VISIBLE);
    }

    private String planTermForCode(String planCode) {
        if ("T7".equals(planCode)) return "7 dias";
        if ("M1".equals(planCode)) return "1 mês";
        if ("M3".equals(planCode)) return "3 meses";
        if ("M6".equals(planCode)) return "6 meses";
        if ("M12".equals(planCode)) return "12 meses";
        return "plano online";
    }

    private void dismissOnlineDialogsForLock() {
        if (adminTokenInput != null) adminTokenInput.setText("");
        adminTokenInput = null;
        AlertDialog issueDialog = onlineLicenseDialog;
        onlineLicenseDialog = null;
        if (issueDialog != null && issueDialog.isShowing()) issueDialog.dismiss();
    }

    private void renderLastOnlineLicense(TextView status, TextView keyOutput, LinearLayout actions) {
        if (lastOnlineLicenseKey == null || !OnlineLicensePlans.isSupported(lastOnlinePlanCode)
                || !OnlineLicensePlans.isProductSupported(lastOnlineProductCode)) return;
        status.setText("Última licença emitida · product_code=" + lastOnlineProductCode
                + " · Plano " + lastOnlinePlanCode + " (" + planTermForCode(lastOnlinePlanCode)
                + "). Validade desde a primeira ativação.");
        status.setTextColor(UiKit.TEXT_PRIMARY);
        keyOutput.setText(lastOnlineLicenseKey);
        keyOutput.setTag(lastOnlineProductCode + "|" + lastOnlinePlanCode);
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
        final String productCode = selectedOnlineProductCode;
        final String productLabel = OnlineLicensePlans.productLabelForCode(productCode);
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
                    UiKit.BORDER_STRONG, 1, 9));
            planSpinner.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 4),
                    UiKit.dp(this, 12), UiKit.dp(this, 4));
            content.addView(planSpinner, UiKit.matchWrapTop(this, 6));
            content.addView(UiKit.label(this,
                    "T7 = 7 dias. M1, M3, M6 e M12 usam meses de calendário; a validade começa na primeira ativação online.",
                    10.5f, UiKit.TEXT_MUTED, false), UiKit.matchWrapTop(this, 6));
        } else {
            planSpinner = null;
            TextView planSummary = UiKit.accentBadge(this,
                    "Plano " + OnlineLicensePlans.codeAt(defaultPlanIndex) + " · "
                            + planTermForCode(OnlineLicensePlans.codeAt(defaultPlanIndex)));
            content.addView(planSummary, UiKit.matchWrap());
        }

        TextView productSummary = UiKit.accentBadge(this,
                "Produto " + productLabel + " · product_code=" + productCode);
        content.addView(productSummary, UiKit.matchWrapTop(this, allowPlanSelection ? 9 : 8));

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
                Object metadata = keyOutput.getTag();
                if (!key.isEmpty() && metadata instanceof String) {
                    String[] values = ((String) metadata).split("\\|", 2);
                    if (values.length == 2
                            && OnlineLicensePlans.isProductSupported(values[0])
                            && OnlineLicensePlans.isSupported(values[1])) {
                        shareOnlineLicense(key, values[0], values[1]);
                    }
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
                        startOnlineIssue(productCode, planCode, adminToken, issueButton,
                                status, keyOutput, actions, dialog);
                    }
                });
            }
        });
        renderLastOnlineLicense(status, keyOutput, actions);
        if (configProblem != null) status.setTextColor(UiKit.TEXT_SECONDARY);
        presentDialog(dialog);
    }

    private void startOnlineIssue(final String productCode, final String planCode,
            final char[] adminToken, final Button issueButton, final TextView status,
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
                                LicenseApiConfig.PUBLIC_API_KEY, adminToken, planCode, productCode);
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
                                lastOnlineProductCode = result.productCode;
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
                            status.setText("Licença " + result.planCode + " ("
                                    + planTermForCode(result.planCode) + ") emitida e registrada. "
                                    + "product_code=" + result.productCode + " gravado no Supabase. "
                                    + "Validade desde a primeira ativação online.");
                            status.setTextColor(UiKit.TEXT_PRIMARY);
                            keyOutput.setText(result.key);
                            keyOutput.setTag(result.productCode + "|" + result.planCode);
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

    private void showOnlineRevokeDialog() {
        final String productCode = selectedOnlineProductCode;
        final String productLabel = OnlineLicensePlans.productLabelForCode(productCode);
        final String configProblem = OnlineLicenseClient.configurationProblem(
                LicenseApiConfig.SUPABASE_URL, LicenseApiConfig.PUBLIC_API_KEY);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = UiKit.dp(this, 18);
        content.setPadding(pad, UiKit.dp(this, 8), pad, UiKit.dp(this, 8));
        scroll.addView(content, UiKit.matchWrap());

        TextView productSummary = UiKit.accentBadge(this,
                "Produto " + productLabel + " · product_code=" + productCode);
        content.addView(productSummary, UiKit.matchWrap());
        TextView warning = UiKit.label(this,
                "A revogação encerra o acesso online desta licença. Cole a chave correta para o produto selecionado.",
                10.5f, UiKit.TEXT_SECONDARY, false);
        warning.setLineSpacing(UiKit.dp(this, 1), 1f);
        content.addView(warning, UiKit.matchWrapTop(this, 10));

        final EditText keyInput = UiKit.input(this, "Chave online para revogar");
        keyInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        keyInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(96)});
        keyInput.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) {
            keyInput.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        }
        content.addView(keyInput, UiKit.matchWrapTop(this, 8));

        TextView hashNotice = UiKit.label(this,
                "A chave será normalizada e convertida em SHA-256 neste aparelho. O texto da chave não será enviado nem salvo.",
                10f, UiKit.TEXT_MUTED, false);
        hashNotice.setLineSpacing(UiKit.dp(this, 1), 1f);
        content.addView(hashNotice, UiKit.matchWrapTop(this, 7));

        final EditText tokenInput = UiKit.input(this, "Token administrativo do Supabase");
        tokenInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        tokenInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(256)});
        tokenInput.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) {
            tokenInput.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        }
        content.addView(tokenInput, UiKit.matchWrapTop(this, 10));

        final TextView status = UiKit.label(this,
                configProblem == null
                        ? "O token é solicitado somente para esta revogação e não é persistido."
                        : configProblem,
                10.5f, configProblem == null ? UiKit.TEXT_MUTED : UiKit.TEXT_SECONDARY, false);
        status.setLineSpacing(UiKit.dp(this, 1), 1f);
        content.addView(status, UiKit.matchWrapTop(this, 8));

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Revogar licença online")
                .setView(scroll)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Revogar", null)
                .create();
        onlineLicenseDialog = dialog;
        adminTokenInput = tokenInput;
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface ignored) {
                keyInput.setText("");
                tokenInput.setText("");
                if (adminTokenInput == tokenInput) adminTokenInput = null;
                if (onlineLicenseDialog == dialog) onlineLicenseDialog = null;
            }
        });
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface ignored) {
                final Button revokeButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                revokeButton.setEnabled(configProblem == null);
                revokeButton.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        if (configProblem != null) {
                            status.setText(configProblem);
                            status.setTextColor(UiKit.TEXT_SECONDARY);
                            return;
                        }
                        String rawKey = keyInput.getText().toString();
                        final String planCode = OnlineLicensePlans.planCodeForKey(rawKey, productCode);
                        if (planCode == null) {
                            status.setText("A chave não corresponde ao produto " + productLabel
                                    + " (product_code=" + productCode + ") ou o formato é inválido.");
                            status.setTextColor(UiKit.TEXT_SECONDARY);
                            keyInput.requestFocus();
                            return;
                        }
                        final String keyHash;
                        try {
                            keyHash = OnlineLicensePlans.hashNormalizedKey(rawKey);
                        } catch (RuntimeException e) {
                            status.setText("Não foi possível validar a chave informada.");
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
                        keyInput.setText("");
                        tokenInput.setText("");
                        startOnlineRevoke(productCode, planCode, keyHash, adminToken,
                                revokeButton, status, dialog);
                    }
                });
            }
        });
        if (configProblem != null) status.setTextColor(UiKit.TEXT_SECONDARY);
        presentDialog(dialog);
    }

    private void startOnlineRevoke(final String productCode, final String planCode,
            final String keyHash, final char[] adminToken, final Button revokeButton,
            final TextView status, final AlertDialog dialog) {
        status.setText("Conectando ao Supabase para revogar product_code=" + productCode + "…");
        status.setTextColor(UiKit.TEXT_MUTED);
        revokeButton.setEnabled(false);
        revokeButton.setText("Revogando…");
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        final Button closeButton = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        if (closeButton != null) closeButton.setEnabled(false);

        try {
            bg.execute(new Runnable() {
                @Override public void run() {
                    OnlineLicenseClient.RevokedLicense revoked = null;
                    String failure = null;
                    try {
                        revoked = OnlineLicenseClient.revoke(LicenseApiConfig.SUPABASE_URL,
                                LicenseApiConfig.PUBLIC_API_KEY, adminToken, productCode, keyHash);
                    } catch (OnlineLicenseClient.LicenseException e) {
                        failure = e.getMessage();
                    } catch (RuntimeException e) {
                        failure = "Falha ao revogar a licença online. Tente novamente.";
                    } finally {
                        Arrays.fill(adminToken, '\0');
                    }
                    final OnlineLicenseClient.RevokedLicense result = revoked;
                    final String error = failure;
                    main.post(new Runnable() {
                        @Override public void run() {
                            if (isFinishing() || !dialog.isShowing()) return;
                            revokeButton.setEnabled(true);
                            revokeButton.setText("Revogar");
                            dialog.setCancelable(true);
                            dialog.setCanceledOnTouchOutside(true);
                            if (closeButton != null) closeButton.setEnabled(true);
                            if (result == null) {
                                status.setText(error == null
                                        ? "Falha ao revogar a licença online. Tente novamente." : error);
                                status.setTextColor(UiKit.TEXT_SECONDARY);
                                return;
                            }
                            if (result.ok && productCode.equals(result.productCode)) {
                                status.setText("Licença revogada no Supabase · product_code="
                                        + result.productCode + " · Plano " + planCode + " ("
                                        + planTermForCode(planCode) + ").");
                                status.setTextColor(UiKit.TEXT_PRIMARY);
                            } else {
                                status.setText("Nenhuma licença ativa para product_code="
                                        + productCode + " foi encontrada.");
                                status.setTextColor(UiKit.TEXT_SECONDARY);
                            }
                        }
                    });
                }
            });
        } catch (RuntimeException e) {
            Arrays.fill(adminToken, '\0');
            revokeButton.setEnabled(true);
            revokeButton.setText("Revogar");
            dialog.setCancelable(true);
            dialog.setCanceledOnTouchOutside(true);
            if (closeButton != null) closeButton.setEnabled(true);
            status.setText("Falha ao iniciar a revogação. Tente novamente.");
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
        int padding = UiKit.dp(this, 20);
        body.setPadding(padding, UiKit.dp(this, 22), padding, UiKit.dp(this, 26));
        scroll.addView(body, UiKit.matchWrap());

        TextView homeEyebrow = UiKit.label(this, "VISÃO GERAL", 10f,
                UiKit.TEXT_MUTED, false);
        homeEyebrow.setLetterSpacing(0.16f);
        body.addView(homeEyebrow, UiKit.matchWrap());
        TextView homeTitle = UiKit.label(this, "Suas licenças, em dia.", 27f,
                UiKit.TEXT_PRIMARY, true);
        homeTitle.setLetterSpacing(-0.04f);
        body.addView(homeTitle, UiKit.matchWrapTop(this, 8));
        TextView homeSubtitle = UiKit.label(this,
                "Gerencie emissões com clareza e controle.", 12f,
                UiKit.TEXT_MUTED, false);
        homeSubtitle.setLineSpacing(UiKit.dp(this, 1), 1f);
        body.addView(homeSubtitle, UiKit.matchWrapTop(this, 3));

        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeRow.setPadding(UiKit.dp(this, 4), UiKit.dp(this, 4),
                UiKit.dp(this, 4), UiKit.dp(this, 4));
        modeRow.setBackground(UiKit.box(this, UiKit.BG_CARD, UiKit.BORDER, 1, 11));
        String[] modeLabels = {"Offline", "Online"};
        int[] modeIcons = {R.drawable.ic_key, R.drawable.ic_nav_online};
        for (int i = 0; i < modeLabels.length; i++) {
            final int mode = i;
            Button modeButton = new Button(this);
            modeButton.setText(modeLabels[i]);
            modeButton.setAllCaps(false);
            modeButton.setSingleLine(true);
            modeButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            modeButton.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
            modeButton.setTextColor(UiKit.TEXT_MUTED);
            modeButton.setMinWidth(0);
            modeButton.setMinimumWidth(0);
            modeButton.setMinHeight(0);
            modeButton.setMinimumHeight(0);
            modeButton.setStateListAnimator(null);
            modeButton.setIncludeFontPadding(false);
            modeButton.setGravity(Gravity.CENTER);
            modeButton.setPadding(UiKit.dp(this, 5), 0, UiKit.dp(this, 5), 0);
            modeButton.setCompoundDrawablePadding(UiKit.dp(this, 5));
            Drawable modeIcon = getDrawable(modeIcons[i]).mutate();
            modeIcon.setBounds(0, 0, UiKit.dp(this, 14), UiKit.dp(this, 14));
            modeIcon.setColorFilter(UiKit.TEXT_MUTED, PorterDuff.Mode.SRC_IN);
            modeButton.setCompoundDrawablesRelative(modeIcon, null, null, null);
            modeButton.setBackground(UiKit.navIdleBackground(this));
            modeButton.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { selectHomeMode(mode); }
            });
            homeModeButtons[i] = modeButton;
            LinearLayout.LayoutParams modeParams = new LinearLayout.LayoutParams(0,
                    UiKit.dp(this, 38), 1f);
            if (i > 0) modeParams.leftMargin = UiKit.dp(this, 4);
            modeRow.addView(modeButton, modeParams);
        }
        body.addView(modeRow, UiKit.matchWrapTop(this, 18));

        offlineHomeView = new LinearLayout(this);
        offlineHomeView.setOrientation(LinearLayout.VERTICAL);
        body.addView(offlineHomeView, UiKit.matchWrapTop(this, 12));

        onlineHomeModeView = new LinearLayout(this);
        onlineHomeModeView.setOrientation(LinearLayout.VERTICAL);
        LinearLayout onlineModeCard = UiKit.card(this, 18);
        LinearLayout onlineModeHeading = new LinearLayout(this);
        onlineModeHeading.setOrientation(LinearLayout.HORIZONTAL);
        onlineModeHeading.setGravity(Gravity.CENTER_VERTICAL);
        onlineModeHeading.addView(UiKit.label(this, "Emissão online", 15f,
                UiKit.TEXT_PRIMARY, true), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        onlineModeHeading.addView(UiKit.accentBadge(this, "HTTPS"));
        onlineModeCard.addView(onlineModeHeading, UiKit.matchWrap());
        TextView onlineModeDescription = UiKit.label(this,
                "Selecione um plano e configure sua conexão na tela de licenças online.",
                12f, UiKit.TEXT_MUTED, false);
        onlineModeDescription.setLineSpacing(UiKit.dp(this, 2), 1f);
        onlineModeCard.addView(onlineModeDescription, UiKit.matchWrapTop(this, 8));
        Button onlineModeAction = UiKit.primaryButton(this, "Abrir Licenças Online", 43);
        onlineModeAction.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { selectTab(TAB_ONLINE); }
        });
        onlineModeCard.addView(onlineModeAction, UiKit.matchWrapTop(this, 12));
        onlineHomeModeView.addView(onlineModeCard, UiKit.matchWrap());
        body.addView(onlineHomeModeView, UiKit.matchWrapTop(this, 12));
        selectHomeMode(homeEmissionMode);

        LinearLayout statsCard = UiKit.card(this, 18);
        offlineHomeView.addView(statsCard, UiKit.matchWrap());

        LinearLayout summaryTop = new LinearLayout(this);
        summaryTop.setOrientation(LinearLayout.HORIZONTAL);
        summaryTop.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout remainColumn = new LinearLayout(this);
        remainColumn.setOrientation(LinearLayout.VERTICAL);
        TextView remainingLabel = UiKit.label(this, "Chaves restantes", 11f,
                UiKit.TEXT_MUTED, false);
        remainingLabel.setSingleLine(true);
        remainingLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        remainColumn.addView(remainingLabel);
        statRemainTv = UiKit.label(this, "0", 43f, UiKit.TEXT_PRIMARY, true);
        statRemainTv.setIncludeFontPadding(false);
        statRemainTv.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        statRemainTv.setLetterSpacing(-0.045f);
        remainColumn.addView(statRemainTv, UiKit.matchWrapTop(this, 5));
        summaryTop.addView(remainColumn, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout nextColumn = new LinearLayout(this);
        nextColumn.setOrientation(LinearLayout.VERTICAL);
        nextColumn.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        TextView nextLabel = UiKit.label(this, "Próxima chave", 11f,
                UiKit.TEXT_MUTED, false);
        nextLabel.setGravity(Gravity.RIGHT);
        nextColumn.addView(nextLabel);
        nextPillTv = UiKit.label(this, "#2000 ↓", 16f, UiKit.TEXT_PRIMARY, true);
        nextPillTv.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        nextPillTv.setSingleLine(true);
        nextPillTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nextColumn.addView(nextPillTv, UiKit.matchWrapTop(this, 7));
        summaryTop.addView(nextColumn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        statsCard.addView(summaryTop, UiKit.matchWrap());

        FrameLayout progressTrack = new FrameLayout(this);
        progressTrack.setBackground(UiKit.box(this, UiKit.BORDER, 0, 0, 3));
        LinearLayout.LayoutParams trackParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 4));
        trackParams.topMargin = UiKit.dp(this, 19);
        statsCard.addView(progressTrack, trackParams);

        progressFill = new View(this);
        progressFill.setBackground(UiKit.box(this, UiKit.ACCENT, 0, 0, 3));
        progressTrack.addView(progressFill, new FrameLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout metrics = new LinearLayout(this);
        metrics.setOrientation(LinearLayout.HORIZONTAL);
        statsCard.addView(metrics, UiKit.matchWrapTop(this, 16));
        statTotalTv = addKpi(metrics, "Total do lote");
        statIssuedTv = addKpi(metrics, "Emitidas");
        orderPillTv = addKpi(metrics, "Ordem de emissão");

        LinearLayout batchStatusRow = new LinearLayout(this);
        batchStatusRow.setOrientation(LinearLayout.HORIZONTAL);
        batchStatusRow.setGravity(Gravity.CENTER_VERTICAL);
        verifiedPillTv = UiKit.accentBadge(this, "Lote importado");
        batchStatusRow.addView(verifiedPillTv, UiKit.matchWrap());
        TextView batchHint = UiKit.label(this,
                "Lote e emissões protegidos neste aparelho.", 10f,
                UiKit.TEXT_MUTED, false);
        batchHint.setSingleLine(true);
        batchHint.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams batchHintParams = UiKit.matchWrap();
        batchHintParams.leftMargin = UiKit.dp(this, 8);
        batchStatusRow.addView(batchHint, batchHintParams);
        statsCard.addView(batchStatusRow, UiKit.matchWrapTop(this, 16));

        LinearLayout issueCard = UiKit.card(this, 18);
        offlineHomeView.addView(issueCard, UiKit.matchWrapTop(this, 14));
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

        resultCard = UiKit.card(this, 14);
        offlineHomeView.addView(resultCard, UiKit.matchWrapTop(this, 14));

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

        LinearLayout chartCard = UiKit.card(this, 18);
        body.addView(chartCard, UiKit.matchWrapTop(this, 14));
        LinearLayout chartTitle = new LinearLayout(this);
        chartTitle.setOrientation(LinearLayout.HORIZONTAL);
        chartTitle.setGravity(Gravity.CENTER_VERTICAL);
        TextView chartTitleTv = UiKit.label(this, "Emissões", 15f,
                UiKit.TEXT_PRIMARY, true);
        chartTitleTv.setSingleLine(true);
        chartTitleTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chartTitle.addView(chartTitleTv, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        chartCountTv = UiKit.label(this, "0 no período", 11f,
                UiKit.TEXT_MUTED, false);
        chartCountTv.setSingleLine(true);
        chartTitle.addView(chartCountTv);
        chartCard.addView(chartTitle, UiKit.matchWrap());

        LinearLayout chartPeriods = new LinearLayout(this);
        chartPeriods.setOrientation(LinearLayout.HORIZONTAL);
        String[] rangeLabels = {"7D", "1M", "6M", "1A"};
        for (int i = 0; i < rangeLabels.length; i++) {
            final int rangeIndex = i;
            TextView rangeButton = UiKit.label(this, rangeLabels[i], 10f,
                    UiKit.TEXT_MUTED, true);
            rangeButton.setGravity(Gravity.CENTER);
            rangeButton.setPadding(UiKit.dp(this, 9), UiKit.dp(this, 6),
                    UiKit.dp(this, 9), UiKit.dp(this, 6));
            rangeButton.setMinHeight(UiKit.dp(this, 28));
            rangeButton.setClickable(true);
            rangeButton.setFocusable(true);
            rangeButton.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { setChartRange(rangeIndex); }
            });
            chartRangeButtons[i] = rangeButton;
            LinearLayout.LayoutParams rangeParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(this, 28));
            if (i > 0) rangeParams.leftMargin = UiKit.dp(this, 5);
            chartPeriods.addView(rangeButton, rangeParams);
        }
        chartCard.addView(chartPeriods, UiKit.matchWrapTop(this, 14));

        chartInfoRow = new LinearLayout(this);
        chartInfoRow.setOrientation(LinearLayout.HORIZONTAL);
        chartInfoRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout chartInfo = new LinearLayout(this);
        chartInfo.setOrientation(LinearLayout.HORIZONTAL);
        chartInfo.setGravity(Gravity.CENTER_VERTICAL);
        chartInfo.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 7),
                UiKit.dp(this, 10), UiKit.dp(this, 7));
        chartInfo.setBackground(UiKit.box(this, UiKit.BG_CARD,
                UiKit.BORDER, 1, 9));
        LinearLayout chartInfoCopy = new LinearLayout(this);
        chartInfoCopy.setOrientation(LinearLayout.VERTICAL);
        chartInfoLabelTv = UiKit.label(this, "", 9.5f, UiKit.TEXT_MUTED, false);
        chartInfoLabelTv.setSingleLine(true);
        chartInfoLabelTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chartInfoValueTv = UiKit.label(this, "0 emissões", 11.5f,
                UiKit.TEXT_PRIMARY, true);
        chartInfoValueTv.setSingleLine(true);
        chartInfoValueTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chartInfoCopy.addView(chartInfoLabelTv);
        chartInfoCopy.addView(chartInfoValueTv, UiKit.matchWrapTop(this, 2));
        chartInfo.addView(chartInfoCopy, UiKit.weightWrap(1f));
        chartTrendTv = UiKit.accentBadge(this, "0%");
        LinearLayout.LayoutParams trendParams = UiKit.matchWrap();
        trendParams.leftMargin = UiKit.dp(this, 9);
        chartInfo.addView(chartTrendTv, trendParams);
        chartInfoRow.addView(chartInfo, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        chartHintTv = UiKit.label(this, "Toque no gráfico", 9.5f,
                UiKit.TEXT_MUTED, false);
        chartHintTv.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        chartHintTv.setSingleLine(true);
        chartHintTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams hintParams = UiKit.matchWrap();
        hintParams.leftMargin = UiKit.dp(this, 8);
        chartInfoRow.addView(chartHintTv, hintParams);
        chartInfoRow.setVisibility(View.GONE);
        chartCard.addView(chartInfoRow, UiKit.matchWrapTop(this, 10));

        issuedChartView = new IssuedChartView(this);
        chartCard.addView(issuedChartView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 132)));
        chartLabelsRow = new LinearLayout(this);
        chartLabelsRow.setOrientation(LinearLayout.HORIZONTAL);
        chartLabelsRow.setGravity(Gravity.CENTER_VERTICAL);
        chartAxisStartTv = UiKit.label(this, "Há 6 meses", 9f,
                UiKit.TEXT_MUTED, false);
        chartAxisStartTv.setSingleLine(true);
        chartAxisEndTv = UiKit.label(this, "Hoje", 9f,
                UiKit.TEXT_MUTED, false);
        chartAxisEndTv.setGravity(Gravity.RIGHT);
        chartLabelsRow.addView(chartAxisStartTv, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        chartLabelsRow.addView(chartAxisEndTv, UiKit.matchWrap());
        chartCard.addView(chartLabelsRow, UiKit.matchWrapTop(this, 6));
        setChartRange(chartRange);

        LinearLayout onlineCard = UiKit.featureCard(this, 14);
        onlineCard.setGravity(Gravity.CENTER_HORIZONTAL);
        body.addView(onlineCard, UiKit.matchWrapTop(this, 12));
        TextView onlineTitle = UiKit.label(this, "Licenças Online via Supabase", 12f,
                UiKit.TEXT_PRIMARY, true);
        onlineTitle.setGravity(Gravity.CENTER);
        onlineCard.addView(onlineTitle, UiKit.matchWrap());
        TextView onlineCopy = UiKit.label(this,
                "Selecione WAS A SENDER ou Macrodiv e emita T7, M1, M3, M6 ou M12 por HTTPS.",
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
        final boolean separated = row.getChildCount() > 0;
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.HORIZONTAL);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        if (separated) {
            View divider = new View(this);
            divider.setBackgroundColor(UiKit.BORDER);
            tile.addView(divider, new LinearLayout.LayoutParams(
                    UiKit.dp(this, 1), UiKit.dp(this, 36)));
        }
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_VERTICAL);
        if (separated) content.setPadding(UiKit.dp(this, 12), 0, 0, 0);
        TextView value = UiKit.label(this, "0", 14f, UiKit.TEXT_PRIMARY, true);
        value.setIncludeFontPadding(false);
        value.setMaxLines(2);
        value.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView caption = UiKit.label(this, title, 9.5f, UiKit.TEXT_MUTED, false);
        caption.setMaxLines(2);
        caption.setEllipsize(android.text.TextUtils.TruncateAt.END);
        content.addView(value);
        content.addView(caption, UiKit.matchWrapTop(this, 5));
        tile.addView(content, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(tile, UiKit.weightWrap(1f));
        return value;
    }

    private void selectHomeMode(int mode) {
        homeEmissionMode = mode == 1 ? 1 : 0;
        if (offlineHomeView != null) {
            offlineHomeView.setVisibility(homeEmissionMode == 0 ? View.VISIBLE : View.GONE);
        }
        if (onlineHomeModeView != null) {
            onlineHomeModeView.setVisibility(homeEmissionMode == 1 ? View.VISIBLE : View.GONE);
        }
        for (int i = 0; i < homeModeButtons.length; i++) {
            Button button = homeModeButtons[i];
            if (button == null) continue;
            boolean selected = i == homeEmissionMode;
            button.setTextColor(selected ? UiKit.ON_ACCENT : UiKit.TEXT_MUTED);
            button.setTypeface(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL);
            button.setBackground(selected
                    ? UiKit.box(this, UiKit.ACCENT, UiKit.ACCENT, 0, 7)
                    : UiKit.navIdleBackground(this));
            Drawable icon = button.getCompoundDrawablesRelative()[0];
            if (icon != null) {
                icon.mutate().setColorFilter(selected ? UiKit.ON_ACCENT : UiKit.TEXT_MUTED,
                        PorterDuff.Mode.SRC_IN);
            }
            button.setSelected(selected);
            button.setContentDescription((i == 0 ? "Offline" : "Online")
                    + (selected ? ", selecionado" : ""));
        }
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
                    ? UiKit.box(this, UiKit.BORDER, UiKit.BORDER_STRONG, 1, 7)
                    : UiKit.rippleBox(this, UiKit.BG_PILL, UiKit.BORDER, 1, 7, false));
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
        int periodTotal = 0;
        for (int value : chartData.values) periodTotal += value;
        if (chartCountTv != null) chartCountTv.setText(periodTotal + " no período");
        if (chartAxisStartTv != null) {
            String[] starts = {"Há 7 dias", "Há 1 mês", "Há 6 meses", "Há 1 ano"};
            chartAxisStartTv.setText(starts[chartRange]);
        }
        if (chartAxisEndTv != null) chartAxisEndTv.setText("Hoje");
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
        if (chartInfoRow != null) {
            chartInfoRow.setVisibility(hasEmissions ? View.VISIBLE : View.GONE);
        }
        if (chartInfoValueTv != null) {
            chartInfoValueTv.setText(chartData.values[index] + " emissões");
        }
        if (chartHintTv != null) {
            chartHintTv.setVisibility(hasEmissions ? View.VISIBLE : View.GONE);
            if (hasEmissions) chartHintTv.setText("Toque no gráfico");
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
            chartTrendTv.setBackground(UiKit.box(this, UiKit.BG_CARD,
                    UiKit.BORDER_STRONG, 1, 5));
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
        private final Paint emptyHintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int[] values = new int[0];
        private int selectedIndex;

        IssuedChartView(Context context) {
            super(context);
            gridPaint.setColor(UiKit.BORDER);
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
            pointHaloPaint.setColor(Color.argb(71, 200, 202, 202));
            pointHaloPaint.setStyle(Paint.Style.FILL);
            guidePaint.setColor(Color.argb(102, 200, 202, 202));
            guidePaint.setStyle(Paint.Style.STROKE);
            guidePaint.setStrokeWidth(UiKit.dp(MainActivity.this, 1));
            guidePaint.setPathEffect(new android.graphics.DashPathEffect(
                    new float[] {UiKit.dp(MainActivity.this, 3), UiKit.dp(MainActivity.this, 3)}, 0));
            emptyStatePaint.setColor(UiKit.TEXT_MUTED);
            emptyStatePaint.setTextAlign(Paint.Align.CENTER);
            emptyStatePaint.setTextSize(TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_SP, 11f,
                    MainActivity.this.getResources().getDisplayMetrics()));
            emptyStatePaint.setTypeface(Typeface.DEFAULT_BOLD);
            emptyHintPaint.setColor(UiKit.TEXT_MUTED);
            emptyHintPaint.setTextAlign(Paint.Align.CENTER);
            emptyHintPaint.setTextSize(TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_SP, 9.5f,
                    MainActivity.this.getResources().getDisplayMetrics()));
            emptyHintPaint.setTypeface(Typeface.DEFAULT);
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
            float gridStep = UiKit.dp(MainActivity.this, 32);
            for (float y = top; y < bottom; y += gridStep) {
                canvas.drawLine(left, y, right, y, gridPaint);
            }
            canvas.drawLine(left, bottom, right, bottom, gridPaint);

            if (!hasPositiveValue(values)) {
                float centerX = (left + right) / 2f;
                float titleY = middle - UiKit.dp(MainActivity.this, 5)
                        - (emptyStatePaint.ascent() + emptyStatePaint.descent()) / 2f;
                float hintY = titleY + UiKit.dp(MainActivity.this, 18);
                canvas.drawText("Nenhuma emissão neste período", centerX,
                        titleY, emptyStatePaint);
                canvas.drawText("Seu gráfico aparece após a primeira emissão.", centerX,
                        hintY, emptyHintPaint);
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
                    new int[] {Color.argb(92, 200, 202, 202),
                            Color.argb(31, 200, 202, 202), Color.TRANSPARENT},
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

        boolean ascending = vault.orderMode == VaultModel.MODE_FORWARD
                || vault.orderMode == VaultModel.MODE_CUSTOM_UP;
        orderPillTv.setText(ascending ? "Crescente" : "Decrescente");
        int nextIdx = vault.peekNextIndex();
        if (nextIdx >= 0) {
            String nextDirection = vault.orderMode == VaultModel.MODE_FORWARD
                    || vault.orderMode == VaultModel.MODE_CUSTOM_UP ? "↑" : "↓";
            nextPillTv.setText("#" + (nextIdx + 1) + " " + nextDirection);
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
        verifiedPillTv.setTextColor(officialBatch ? UiKit.SUCCESS : UiKit.TEXT_SECONDARY);
        verifiedPillTv.setBackground(UiKit.box(this,
                officialBatch ? UiKit.SUCCESS_BG : UiKit.BG_CARD,
                officialBatch ? UiKit.SUCCESS_BORDER : UiKit.BORDER_STRONG,
                1, 5));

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
        int p = UiKit.dp(this, 20);
        col.setPadding(p, UiKit.dp(this, 22), p, 0);

        TextView eyebrow = UiKit.label(this, "RASTREABILIDADE", 10f,
                UiKit.TEXT_MUTED, false);
        eyebrow.setLetterSpacing(0.16f);
        col.addView(eyebrow, UiKit.matchWrap());
        TextView title = UiKit.label(this, "Histórico", 27f,
                UiKit.TEXT_PRIMARY, true);
        title.setLetterSpacing(-0.04f);
        col.addView(title, UiKit.matchWrapTop(this, 8));
        historySummaryTv = UiKit.label(this,
                "Encontre cada emissão em poucos toques.", 12f,
                UiKit.TEXT_MUTED, false);
        col.addView(historySummaryTv, UiKit.matchWrapTop(this, 3));

        historySearchEt = UiKit.input(this, "Buscar cliente, #número ou chave");
        Drawable searchIcon = getDrawable(R.drawable.ic_search).mutate();
        searchIcon.setColorFilter(UiKit.TEXT_MUTED, PorterDuff.Mode.SRC_IN);
        searchIcon.setBounds(0, 0, UiKit.dp(this, 16), UiKit.dp(this, 16));
        historySearchEt.setCompoundDrawablePadding(UiKit.dp(this, 9));
        historySearchEt.setCompoundDrawablesRelative(searchIcon, null, null, null);
        historySearchEt.setEllipsize(android.text.TextUtils.TruncateAt.END);
        historySearchEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refreshHistory(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        col.addView(historySearchEt, UiKit.matchWrapTop(this, 18));

        android.widget.HorizontalScrollView filtersScroll = new android.widget.HorizontalScrollView(this);
        filtersScroll.setHorizontalScrollBarEnabled(false);
        filtersScroll.setVerticalScrollBarEnabled(false);
        filtersScroll.setFillViewport(false);
        filtersScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout filters = new LinearLayout(this);
        filters.setOrientation(LinearLayout.HORIZONTAL);
        String[] filterLabels = {"Todas", "7 dias", "Com nota", "PC / Manual"};
        for (int i = 0; i < filterLabels.length; i++) {
            final int filterIndex = i;
            TextView filter = UiKit.pill(this, filterLabels[i], UiKit.BG_PILL,
                    UiKit.BORDER, UiKit.TEXT_MUTED);
            filter.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            filter.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 6),
                    UiKit.dp(this, 10), UiKit.dp(this, 6));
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
        col.addView(filtersScroll, UiKit.matchWrapTop(this, 13));
        refreshHistoryFilterStyles();

        LinearLayout recordsHeader = new LinearLayout(this);
        recordsHeader.setOrientation(LinearLayout.HORIZONTAL);
        recordsHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView recordsTitle = UiKit.label(this, "Emissões registradas", 14f,
                UiKit.TEXT_PRIMARY, true);
        recordsHeader.addView(recordsTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        historyCountTv = UiKit.label(this, "0 registros", 10.5f,
                UiKit.TEXT_MUTED, false);
        historyCountTv.setSingleLine(true);
        recordsHeader.addView(historyCountTv);
        col.addView(recordsHeader, UiKit.matchWrapTop(this, 20));

        historyEmptyView = UiKit.card(this, 20);
        historyEmptyView.setGravity(Gravity.CENTER);
        ImageView emptyIcon = new ImageView(this);
        emptyIcon.setImageResource(R.drawable.ic_nav_history);
        emptyIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        emptyIcon.setColorFilter(UiKit.TEXT_SECONDARY, PorterDuff.Mode.SRC_IN);
        historyEmptyView.addView(emptyIcon, new LinearLayout.LayoutParams(
                UiKit.dp(this, 26), UiKit.dp(this, 26)));
        historyEmptyTitleTv = UiKit.label(this, "Seu histórico começa aqui", 13f,
                UiKit.TEXT_PRIMARY, true);
        historyEmptyTitleTv.setGravity(Gravity.CENTER);
        historyEmptyView.addView(historyEmptyTitleTv, UiKit.matchWrapTop(this, 10));
        historyEmptyTv = UiKit.label(this,
                "Após emitir sua primeira chave, encontre os dados do cliente e da licença nesta tela.",
                11f, UiKit.TEXT_MUTED, false);
        historyEmptyTv.setGravity(Gravity.CENTER);
        historyEmptyTv.setLineSpacing(UiKit.dp(this, 2), 1f);
        historyEmptyTv.setMaxLines(3);
        historyEmptyTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        historyEmptyView.addView(historyEmptyTv, UiKit.matchWrapTop(this, 5));
        historyEmptyView.setVisibility(View.GONE);
        col.addView(historyEmptyView, UiKit.matchWrapTop(this, 12));

        historyListView = new ListView(this);
        historyListView.setBackgroundColor(Color.TRANSPARENT);
        historyListView.setVerticalScrollBarEnabled(false);
        historyListView.setCacheColorHint(Color.TRANSPARENT);
        historyListView.setDivider(new ColorDrawable(Color.TRANSPARENT));
        historyListView.setDividerHeight(UiKit.dp(this, 8));
        historyListView.setSelector(new ColorDrawable(0));
        historyListView.setClipToPadding(false);
        historyListView.setPadding(0, UiKit.dp(this, 10), 0, UiKit.dp(this, 20));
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
            button.setTextColor(selected ? UiKit.TEXT_PRIMARY : UiKit.TEXT_MUTED);
            button.setBackground(selected
                    ? UiKit.box(this, UiKit.BORDER, UiKit.BORDER_STRONG, 1, 7)
                    : UiKit.rippleBox(this, UiKit.BG_PILL, UiKit.BORDER, 1, 7, false));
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
        historyCountTv.setText(filteredHistory.size() + " registro"
                + (filteredHistory.size() == 1 ? "" : "s"));
        historyEmptyView.setVisibility(filteredHistory.isEmpty() ? View.VISIBLE : View.GONE);
        if (totalIssued == 0) {
            historyEmptyTitleTv.setText("Seu histórico começa aqui");
            historyEmptyTv.setText("Após emitir sua primeira chave, encontre os dados do cliente e da licença nesta tela.");
        } else {
            historyEmptyTitleTv.setText("Nenhuma emissão encontrada");
            historyEmptyTv.setText("Não há registros para esta busca ou filtro.");
        }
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
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int padding = UiKit.dp(this, 20);
        body.setPadding(padding, UiKit.dp(this, 22), padding, UiKit.dp(this, 26));
        scroll.addView(body, UiKit.matchWrap());

        TextView eyebrow = UiKit.label(this, "DO SEU JEITO", 10f,
                UiKit.TEXT_MUTED, false);
        eyebrow.setLetterSpacing(0.16f);
        body.addView(eyebrow, UiKit.matchWrap());
        TextView title = UiKit.label(this, "Ajustes", 27f,
                UiKit.TEXT_PRIMARY, true);
        title.setLetterSpacing(-0.04f);
        body.addView(title, UiKit.matchWrapTop(this, 8));
        body.addView(UiKit.label(this,
                "Organize o lote e mantenha seu acesso protegido.", 12f,
                UiKit.TEXT_MUTED, false), UiKit.matchWrapTop(this, 3));

        TextView orderSection = UiKit.label(this, "ORDEM DE EMISSÃO & PC", 10f,
                UiKit.TEXT_MUTED, false);
        orderSection.setLetterSpacing(0.14f);
        body.addView(orderSection, UiKit.matchWrapTop(this, 22));
        LinearLayout orderCard = UiKit.card(this, 0);
        orderCard.setClipToOutline(true);
        body.addView(orderCard, UiKit.matchWrapTop(this, 10));
        settingsOrderSummaryTv = UiKit.label(this, "", 10f,
                UiKit.TEXT_MUTED, false);
        settingsOrderSummaryTv.setLineSpacing(UiKit.dp(this, 1), 1f);
        settingsOrderSummaryTv.setMaxLines(2);
        settingsOrderSummaryTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        settingsOrderSummaryTv.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 13),
                UiKit.dp(this, 16), UiKit.dp(this, 10));
        orderCard.addView(settingsOrderSummaryTv, UiKit.matchWrap());
        orderCard.addView(settingsActionRow("Ordem e número inicial",
                "Escolha a sequência e o ponto de partida", false, new View.OnClickListener() {
                    @Override public void onClick(View view) { showOrderDialog(); }
                }), UiKit.matchWrap());
        orderCard.addView(settingsActionRow("Marcar faixa como emitida",
                "Sincronize as emissões feitas no PC", false, new View.OnClickListener() {
                    @Override public void onClick(View view) { showMarkRangeDialog(); }
                }), UiKit.matchWrap());
        orderCard.addView(settingsActionRow("Marcar chave específica",
                "Localize pelo número ou pela chave", false, new View.OnClickListener() {
                    @Override public void onClick(View view) { showMarkKeyDialog(); }
                }), UiKit.matchWrap());

        TextView backupSection = UiKit.label(this, "LOTE & BACKUP DE EMITIDAS", 10f,
                UiKit.TEXT_MUTED, false);
        backupSection.setLetterSpacing(0.14f);
        body.addView(backupSection, UiKit.matchWrapTop(this, 22));
        LinearLayout backupCard = UiKit.card(this, 0);
        backupCard.setClipToOutline(true);
        body.addView(backupCard, UiKit.matchWrapTop(this, 10));
        TextView backupCopy = UiKit.label(this,
                "Somente as chaves emitidas são exportadas; chaves livres não saem do cofre.",
                10f, UiKit.TEXT_MUTED, false);
        backupCopy.setLineSpacing(UiKit.dp(this, 1), 1f);
        backupCopy.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 14),
                UiKit.dp(this, 16), UiKit.dp(this, 5));
        backupCard.addView(backupCopy, UiKit.matchWrap());
        settingsBatchInfoTv = UiKit.label(this, "", 10f,
                UiKit.TEXT_SECONDARY, false);
        settingsBatchInfoTv.setLineSpacing(UiKit.dp(this, 1), 1f);
        settingsBatchInfoTv.setMaxLines(3);
        settingsBatchInfoTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        settingsBatchInfoTv.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 2),
                UiKit.dp(this, 16), UiKit.dp(this, 12));
        backupCard.addView(settingsBatchInfoTv, UiKit.matchWrap());
        backupCard.addView(settingsActionRow("Reimportar / trocar lote",
                "Carregar arquivo do lote de chaves", false, new View.OnClickListener() {
                    @Override public void onClick(View view) { openBatchPicker(); }
                }), UiKit.matchWrap());
        backupCard.addView(settingsActionRow("Importar backup",
                "Restaurar o registro de chaves emitidas", false, new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        suppressNextAutoLock = true;
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("*/*");
                        startActivityForResult(intent, REQ_IMPORT_BACKUP);
                    }
                }), UiKit.matchWrap());
        backupCard.addView(settingsActionRow("Exportar JSON",
                "Backup estruturado das emitidas", false, new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        createExportFile("was-keygen-backup.json", "application/json", REQ_EXPORT_JSON);
                    }
                }), UiKit.matchWrap());
        backupCard.addView(settingsActionRow("Exportar TXT",
                "Lista legível para consulta", false, new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        createExportFile("was-keygen-emitidas.txt", "text/plain", REQ_EXPORT_TXT);
                    }
                }), UiKit.matchWrap());

        TextView securitySection = UiKit.label(this, "SEGURANÇA", 10f,
                UiKit.TEXT_MUTED, false);
        securitySection.setLetterSpacing(0.14f);
        body.addView(securitySection, UiKit.matchWrapTop(this, 22));
        LinearLayout securityCard = UiKit.card(this, 0);
        securityCard.setClipToOutline(true);
        body.addView(securityCard, UiKit.matchWrapTop(this, 10));
        securityCard.addView(settingsActionRow("Alterar PIN",
                "Atualize o código de acesso ao cofre", false, new View.OnClickListener() {
                    @Override public void onClick(View view) { showChangePinDialog(); }
                }), UiKit.matchWrap());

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
        securityCard.addView(settingsToggleRow("Bloquear capturas de tela",
                "FLAG_SECURE · ativo por padrão no app", secureCheck), UiKit.matchWrap());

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
                "Incluir texto ao compartilhar a licença", waTplCheck), UiKit.matchWrap());

        TextView dangerSection = UiKit.label(this, "ZONA DE EXCLUSÃO", 10f,
                UiKit.TEXT_MUTED, false);
        dangerSection.setLetterSpacing(0.14f);
        body.addView(dangerSection, UiKit.matchWrapTop(this, 22));
        LinearLayout dangerCard = UiKit.card(this, 0);
        dangerCard.setClipToOutline(true);
        body.addView(dangerCard, UiKit.matchWrapTop(this, 10));
        dangerCard.addView(settingsActionRow("Apagar lote e histórico",
                "Remove todos os dados do cofre no app", true,
                new View.OnClickListener() {
                    @Override public void onClick(View view) { confirmWipe(); }
                }), UiKit.matchWrap());

        TextView version = UiKit.label(this,
                "WAS Keygen v1.2.1 • online + offline • sem token embutido",
                9.5f, UiKit.TEXT_MUTED, false);
        version.setGravity(Gravity.CENTER);
        body.addView(version, UiKit.matchWrapTop(this, 16));
        return scroll;
    }

    private int settingsIconFor(String title) {
        String value = title.toLowerCase(Locale.US);
        if (value.contains("pin") || value.contains("capturas")) return R.drawable.ic_lock;
        if (value.contains("backup") || value.contains("exportar")
                || value.contains("importar") || value.contains("lote")) {
            return R.drawable.ic_nav_history;
        }
        if (value.contains("chave") || value.contains("faixa")) return R.drawable.ic_key;
        return R.drawable.ic_nav_settings;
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
        row.setMinimumHeight(UiKit.dp(this, 67));
        row.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 12),
                UiKit.dp(this, 14), UiKit.dp(this, 12));
        if (danger) {
            row.setBackground(UiKit.rippleBox(this, UiKit.DANGER_BG,
                    UiKit.DANGER_BORDER, 1, 9, false));
        } else {
            row.setBackground(UiKit.rippleBox(this, Color.TRANSPARENT,
                    0, 0, 0, false));
        }

        ImageView icon = new ImageView(this);
        icon.setImageResource(settingsIconFor(title));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setColorFilter(danger ? UiKit.DANGER_TEXT : UiKit.TEXT_SECONDARY,
                PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(
                UiKit.dp(this, 17), UiKit.dp(this, 17));
        iconParams.rightMargin = UiKit.dp(this, 12);
        row.addView(icon, iconParams);

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = UiKit.label(this, title, 12f,
                danger ? UiKit.DANGER_TEXT : UiKit.TEXT_PRIMARY, false);
        titleView.setMaxLines(2);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(titleView);
        TextView subtitleView = UiKit.label(this, subtitle, 10f,
                UiKit.TEXT_MUTED, false);
        subtitleView.setMaxLines(2);
        subtitleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(subtitleView, UiKit.matchWrapTop(this, 4));
        row.addView(labels, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView arrow = UiKit.label(this, "›", 18f,
                danger ? UiKit.DANGER_TEXT : UiKit.TEXT_MUTED, false);
        arrow.setGravity(Gravity.CENTER);
        row.addView(arrow, new LinearLayout.LayoutParams(
                UiKit.dp(this, 18), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setOnClickListener(listener);

        if (danger) {
            outer = row;
        } else {
            outer.addView(headerDivider(), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 1)));
            outer.addView(row, UiKit.matchWrap());
        }
        return outer;
    }

    private LinearLayout settingsToggleRow(String title, String subtitle, ToggleControl toggle) {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.addView(headerDivider(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 1)));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 12),
                UiKit.dp(this, 14), UiKit.dp(this, 12));
        row.setMinimumHeight(UiKit.dp(this, 67));

        ImageView icon = new ImageView(this);
        icon.setImageResource(title.toLowerCase(Locale.US).contains("capturas")
                ? R.drawable.ic_shield : R.drawable.ic_nav_online);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setColorFilter(UiKit.TEXT_SECONDARY, PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(
                UiKit.dp(this, 17), UiKit.dp(this, 17));
        iconParams.rightMargin = UiKit.dp(this, 12);
        row.addView(icon, iconParams);

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = UiKit.label(this, title, 12f,
                UiKit.TEXT_PRIMARY, false);
        titleView.setMaxLines(2);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(titleView);
        TextView subtitleView = UiKit.label(this, subtitle, 10f,
                UiKit.TEXT_MUTED, false);
        subtitleView.setMaxLines(2);
        subtitleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(subtitleView, UiKit.matchWrapTop(this, 4));
        row.addView(labels, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(toggle, new LinearLayout.LayoutParams(
                UiKit.dp(this, 34), UiKit.dp(this, 20)));
        outer.addView(row, UiKit.matchWrap());
        return outer;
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
            int available = getResources().getDisplayMetrics().widthPixels - UiKit.dp(this, 36);
            int width = Math.max(UiKit.dp(this, 1), Math.min(UiKit.dp(this, 420), available));
            window.setBackgroundDrawable(UiKit.box(this, UiKit.BG_CARD,
                    UiKit.BORDER_STRONG, 1, 18));
            window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
            window.setDimAmount(0.80f);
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

    private void shareOnlineLicense(String key, String productCode, String planCode) {
        if (!OnlineLicensePlans.isProductSupported(productCode)
                || !OnlineLicensePlans.isSupported(planCode)) return;
        String productLabel = OnlineLicensePlans.productLabelForCode(productCode);
        String text = "Sua licença " + productLabel + " (product_code=" + productCode
                + ", plano " + planCode + " · " + planTermForCode(planCode) + "): \n\n" + key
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
