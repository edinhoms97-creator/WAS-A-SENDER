package com.wasasender.keygen;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Native dark-graphite skin shared by the production screens. */
public final class UiKit {
    public static final int BG_CANVAS = Color.parseColor("#090909");
    public static final int BG_SURFACE = Color.parseColor("#090909");
    public static final int BG_CARD = Color.parseColor("#161717");
    public static final int BG_ELEVATED = Color.parseColor("#161717");
    public static final int BG_INPUT = Color.parseColor("#090909");
    public static final int BG_PILL = Color.parseColor("#161717");

    public static final int BORDER = Color.parseColor("#2C2E2E");
    public static final int BORDER_STRONG = Color.parseColor("#3D4040");
    public static final int TEXT_MUTED = Color.parseColor("#9EA2A2");
    public static final int TEXT_SECONDARY = Color.parseColor("#B6B8B8");
    public static final int TEXT_PRIMARY = Color.parseColor("#F4F5F5");

    public static final int ACCENT = Color.parseColor("#C8CACA");
    public static final int ACCENT_MID = Color.parseColor("#B6B8B8");
    public static final int ACCENT_DARK = Color.parseColor("#9EA2A2");
    public static final int ACCENT_HOVER = Color.parseColor("#F4F5F5");
    public static final int ACCENT_DEEP = Color.parseColor("#2C2E2E");
    public static final int ACCENT_BORDER = Color.parseColor("#3D4040");
    public static final int ON_ACCENT = Color.parseColor("#090909");

    // Semantic color is reserved for successful states, issued badges and WhatsApp actions.
    public static final int SUCCESS = Color.parseColor("#8CC9A0");
    public static final int SUCCESS_BG = Color.parseColor("#268CC9A0");
    public static final int SUCCESS_BORDER = Color.parseColor("#708CC9A0");
    public static final int DANGER_BG = Color.parseColor("#20090909");
    public static final int DANGER_BORDER = Color.parseColor("#70E99C9C");
    public static final int DANGER_TEXT = Color.parseColor("#E99C9C");

    public static final int RIPPLE_LIGHT = Color.parseColor("#22FFFFFF");
    public static final int RIPPLE_DARK = Color.parseColor("#22000000");

    private UiKit() { }

    public static int dp(Context ctx, float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }

    public static Drawable screenBackground(Context ctx) {
        return new ColorDrawable(BG_CANVAS);
    }

    public static Drawable radialGlowCircle(Context ctx) {
        return box(ctx, BG_CARD, BORDER_STRONG, 1, 20);
    }

    public static GradientDrawable box(Context ctx, int fill, int stroke, float strokeDp, float radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(ctx, radiusDp));
        if (strokeDp > 0 && stroke != 0) {
            drawable.setStroke(Math.max(1, dp(ctx, strokeDp)), stroke);
        }
        return drawable;
    }

    public static GradientDrawable gradientBox(Context ctx, int[] colors, int stroke, float strokeDp, float radiusDp) {
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors);
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setCornerRadius(dp(ctx, radiusDp));
        if (strokeDp > 0 && stroke != 0) {
            drawable.setStroke(Math.max(1, dp(ctx, strokeDp)), stroke);
        }
        return drawable;
    }

    public static Drawable rippleBox(Context ctx, int fill, int stroke, float strokeDp,
            float radiusDp, boolean darkRipple) {
        GradientDrawable content = box(ctx, fill, stroke, strokeDp, radiusDp);
        GradientDrawable mask = box(ctx, Color.WHITE, 0, 0, radiusDp);
        return new RippleDrawable(
                ColorStateList.valueOf(darkRipple ? RIPPLE_DARK : RIPPLE_LIGHT), content, mask);
    }

    private static Drawable gradientRippleBox(Context ctx, int[] colors, int stroke,
            float strokeDp, float radiusDp, boolean darkRipple) {
        GradientDrawable content = gradientBox(ctx, colors, stroke, strokeDp, radiusDp);
        GradientDrawable mask = box(ctx, Color.WHITE, 0, 0, radiusDp);
        return new RippleDrawable(
                ColorStateList.valueOf(darkRipple ? RIPPLE_DARK : RIPPLE_LIGHT), content, mask);
    }

    private static Drawable cardBackground(Context ctx, int stroke, boolean glow, boolean feature) {
        int[] colors = feature
                ? new int[] {Color.parseColor("#1b1c1c"), BG_CARD, Color.parseColor("#141515")}
                : glow
                        ? new int[] {Color.parseColor("#1b1d1d"), BG_CARD, Color.parseColor("#151616")}
                        : new int[] {Color.parseColor("#1a1b1b"), BG_CARD, Color.parseColor("#131414")};
        GradientDrawable background = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, colors);
        background.setShape(GradientDrawable.RECTANGLE);
        background.setCornerRadius(dp(ctx, 16));
        background.setStroke(dp(ctx, 1), stroke);
        return background;
    }

    private static LinearLayout card(Context ctx, int padDp, boolean glow, boolean feature,
            int strokeColor) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardBackground(ctx, strokeColor, glow, feature));
        card.setElevation(0);
        int padding = dp(ctx, padDp);
        card.setPadding(padding, padding, padding, padding);
        return card;
    }

    private static LinearLayout card(Context ctx, int padDp, boolean glow, boolean feature) {
        return card(ctx, padDp, glow, feature, glow ? BORDER_STRONG : BORDER);
    }

    public static LinearLayout card(Context ctx, int padDp) {
        return card(ctx, padDp, false, false);
    }

    public static LinearLayout glowCard(Context ctx, int padDp) {
        return card(ctx, padDp, true, false);
    }

    public static LinearLayout highlightGlowCard(Context ctx, int padDp) {
        return card(ctx, padDp, true, false, ACCENT_BORDER);
    }

    public static LinearLayout featureCard(Context ctx, int padDp) {
        return card(ctx, padDp, true, true);
    }

    public static TextView label(Context ctx, String text, float sp, int color, boolean bold) {
        TextView view = new TextView(ctx);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        view.setTextColor(color);
        if (bold) view.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        return view;
    }

    public static TextView badgeW(Context ctx, int sizeDp, float textSp, float radiusDp) {
        TextView view = label(ctx, "W", textSp > 0f ? textSp : 14f, ON_ACCENT, true);
        view.setGravity(Gravity.CENTER);
        view.setIncludeFontPadding(false);
        view.setBackground(gradientBox(ctx, new int[] {ACCENT_HOVER, ACCENT_DARK},
                ACCENT_BORDER, 1, radiusDp > 0f ? radiusDp : 12f));
        int size = dp(ctx, sizeDp);
        view.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return view;
    }

    public static TextView pill(Context ctx, String text, int fill, int stroke, int textColor) {
        TextView view = label(ctx, text, 10.5f, textColor, true);
        view.setBackground(gradientRippleBox(ctx,
                new int[] {Color.parseColor("#1b1c1c"), fill, Color.parseColor("#101111")},
                stroke, 1, 7, false));
        view.setPadding(dp(ctx, 12), dp(ctx, 4), dp(ctx, 12), dp(ctx, 4));
        view.setSingleLine(true);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        view.setClickable(true);
        view.setFocusable(true);
        return view;
    }

    public static TextView activePill(Context ctx, String text) {
        TextView view = label(ctx, text, 10.5f, ON_ACCENT, true);
        view.setBackground(box(ctx, ACCENT, ACCENT, 0, 7));
        view.setPadding(dp(ctx, 12), dp(ctx, 4), dp(ctx, 12), dp(ctx, 4));
        view.setSingleLine(true);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return view;
    }

    public static TextView successBadge(Context ctx, String text) {
        TextView view = label(ctx, text, 9.5f, SUCCESS, true);
        view.setBackground(box(ctx, SUCCESS_BG, SUCCESS_BORDER, 1, 5));
        view.setPadding(dp(ctx, 8), dp(ctx, 2), dp(ctx, 8), dp(ctx, 2));
        view.setSingleLine(true);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return view;
    }

    public static TextView accentBadge(Context ctx, String text) {
        TextView view = label(ctx, text, 9.5f, TEXT_SECONDARY, true);
        view.setBackground(box(ctx, BG_CARD, BORDER_STRONG, 1, 5));
        view.setPadding(dp(ctx, 8), dp(ctx, 2), dp(ctx, 8), dp(ctx, 2));
        view.setSingleLine(true);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return view;
    }

    public static Drawable radioBackground(Context ctx) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_checked},
                gradientBox(ctx,
                        new int[] {Color.parseColor("#5c5e5e"), Color.parseColor("#262828")},
                        Color.parseColor("#5cc8caca"), 1, 9));
        states.addState(new int[] {}, box(ctx, BG_INPUT, BORDER, 1, 9));
        return states;
    }

    public static Drawable navContainerBackground(Context ctx) {
        GradientDrawable background = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {Color.parseColor("#eb1b1c1c"), Color.parseColor("#eb0d0e0e")});
        background.setCornerRadius(dp(ctx, 22));
        background.setStroke(dp(ctx, 1), BORDER);
        return background;
    }

    public static Drawable navSelectedBackground(Context ctx) {
        return box(ctx, BG_CARD, BORDER, 1, 9);
    }

    public static Drawable navIdleBackground(Context ctx) {
        GradientDrawable content = box(ctx, Color.TRANSPARENT, 0, 0, 9);
        GradientDrawable mask = box(ctx, Color.WHITE, 0, 0, 9);
        return new RippleDrawable(ColorStateList.valueOf(RIPPLE_LIGHT), content, mask);
    }

    public static Button primaryButton(Context ctx, String text, int heightDp) {
        Button button = new Button(ctx);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        button.setSingleLine(true);
        button.setEllipsize(android.text.TextUtils.TruncateAt.END);
        button.setTextColor(ON_ACCENT);
        button.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        button.setStateListAnimator(null);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        GradientDrawable content = box(ctx, ACCENT, ACCENT, 0, 9);
        GradientDrawable mask = box(ctx, Color.WHITE, 0, 0, 9);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(RIPPLE_DARK), content, mask));
        button.setMinHeight(dp(ctx, heightDp));
        button.setMinimumHeight(dp(ctx, heightDp));
        button.setPadding(dp(ctx, 12), 0, dp(ctx, 12), 0);
        button.setGravity(Gravity.CENTER);
        return button;
    }

    public static Button secondaryButton(Context ctx, String text, int heightDp) {
        Button button = new Button(ctx);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        button.setSingleLine(true);
        button.setEllipsize(android.text.TextUtils.TruncateAt.END);
        button.setTextColor(TEXT_PRIMARY);
        button.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        button.setStateListAnimator(null);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setBackground(gradientRippleBox(ctx,
                new int[] {Color.parseColor("#242626"), BG_ELEVATED, Color.parseColor("#141515")},
                BORDER_STRONG, 1, 9, false));
        button.setMinHeight(dp(ctx, heightDp));
        button.setMinimumHeight(dp(ctx, heightDp));
        button.setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0);
        button.setGravity(Gravity.CENTER);
        return button;
    }

    public static Button successButton(Context ctx, String text, int heightDp) {
        Button button = secondaryButton(ctx, text, heightDp);
        button.setTextColor(SUCCESS);
        button.setBackground(rippleBox(ctx, BG_CARD, SUCCESS_BORDER, 1, 9, false));
        return button;
    }

    public static Button dangerButton(Context ctx, String text, int heightDp) {
        Button button = secondaryButton(ctx, text, heightDp);
        button.setTextColor(DANGER_TEXT);
        button.setBackground(rippleBox(ctx, DANGER_BG, DANGER_BORDER, 1, 9, false));
        return button;
    }

    public static EditText input(Context ctx, String hint) {
        EditText input = new EditText(ctx);
        input.setHint(hint);
        input.setHintTextColor(TEXT_MUTED);
        input.setTextColor(TEXT_PRIMARY);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setIncludeFontPadding(false);
        input.setBackground(gradientBox(ctx,
                new int[] {Color.parseColor("#171818"), BG_INPUT, Color.parseColor("#0d0d0d")},
                BORDER_STRONG, 1, 9));
        input.setMinHeight(dp(ctx, 43));
        input.setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 12), dp(ctx, 8));
        input.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View view, boolean focused) {
                view.setBackground(gradientBox(ctx,
                        new int[] {Color.parseColor("#171818"), BG_INPUT, Color.parseColor("#0d0d0d")},
                        focused ? ACCENT : BORDER_STRONG, 1, 9));
            }
        });
        return input;
    }

    public static View divider(Context ctx, int marginTopDp, int marginBottomDp) {
        View view = new View(ctx);
        view.setBackgroundColor(BORDER);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 1)));
        params.topMargin = dp(ctx, marginTopDp);
        params.bottomMargin = dp(ctx, marginBottomDp);
        view.setLayoutParams(params);
        return view;
    }

    public static View spacer(Context ctx, int widthDp, int heightDp) {
        View view = new View(ctx);
        view.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, widthDp), dp(ctx, heightDp)));
        return view;
    }

    public static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    public static LinearLayout.LayoutParams matchWrapTop(Context ctx, int topDp) {
        LinearLayout.LayoutParams params = matchWrap();
        params.topMargin = dp(ctx, topDp);
        return params;
    }

    public static LinearLayout.LayoutParams weightWrap(float weight) {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight);
    }
}
