package com.wasasender.keygen;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Paleta monocromatica e componentes estilizados alinhados ao WAS A SENDER
 * (preto, cinza escuro e cinza claro — zero verde).
 */
public final class UiKit {
    public static final int BG_CANVAS = Color.parseColor("#050505");
    public static final int BG_SURFACE = Color.parseColor("#090909");
    public static final int BG_CARD = Color.parseColor("#0f0f10");
    public static final int BG_ELEVATED = Color.parseColor("#161717");
    public static final int BG_INPUT = Color.parseColor("#0a0a0a");

    public static final int BORDER = Color.parseColor("#2a2b2b");
    public static final int BORDER_STRONG = Color.parseColor("#3c3e3e");
    public static final int TEXT_MUTED = Color.parseColor("#909292");
    public static final int TEXT_SECONDARY = Color.parseColor("#b6b8b8");
    public static final int TEXT_PRIMARY = Color.parseColor("#f3f4f4");

    public static final int ACCENT = Color.parseColor("#c8caca");
    public static final int ACCENT_HOVER = Color.parseColor("#dcdddd");
    public static final int ACCENT_DEEP = Color.parseColor("#242626");
    public static final int ON_ACCENT = Color.parseColor("#0d0d0d");

    public static final int RIPPLE_LIGHT = Color.parseColor("#33ffffff");
    public static final int RIPPLE_DARK = Color.parseColor("#33000000");

    public static final int DANGER_BG = Color.parseColor("#231212");
    public static final int DANGER_BORDER = Color.parseColor("#5c2626");
    public static final int DANGER_TEXT = Color.parseColor("#e8b4b4");

    private UiKit() { }

    public static int dp(Context ctx, float v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable box(Context ctx, int fill, int stroke, float strokeDp, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fill);
        gd.setCornerRadius(dp(ctx, radiusDp));
        if (strokeDp > 0 && stroke != 0) {
            gd.setStroke(Math.max(1, dp(ctx, strokeDp)), stroke);
        }
        return gd;
    }

    public static Drawable rippleBox(Context ctx, int fill, int stroke, float strokeDp, float radiusDp, boolean darkRipple) {
        GradientDrawable content = box(ctx, fill, stroke, strokeDp, radiusDp);
        GradientDrawable mask = box(ctx, Color.WHITE, 0, 0, radiusDp);
        return new RippleDrawable(
                ColorStateList.valueOf(darkRipple ? RIPPLE_DARK : RIPPLE_LIGHT),
                content,
                mask);
    }

    public static LinearLayout card(Context ctx, int padDp) {
        LinearLayout ll = new LinearLayout(ctx);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setBackground(box(ctx, BG_CARD, BORDER, 1, 14));
        int p = dp(ctx, padDp);
        ll.setPadding(p, p, p, p);
        return ll;
    }

    public static TextView label(Context ctx, String text, float sp, int color, boolean bold) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    public static TextView badgeW(Context ctx, int sizeDp, float textSp, float radiusDp) {
        TextView tv = new TextView(ctx);
        tv.setText("W");
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
        tv.setTextColor(ON_ACCENT);
        tv.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(box(ctx, ACCENT, 0, 0, radiusDp));
        int sz = dp(ctx, sizeDp);
        tv.setLayoutParams(new LinearLayout.LayoutParams(sz, sz));
        return tv;
    }

    public static TextView pill(Context ctx, String text, int fill, int stroke, int textColor) {
        TextView tv = label(ctx, text, 11.5f, textColor, true);
        tv.setBackground(box(ctx, fill, stroke, 1, 99));
        tv.setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 10), dp(ctx, 4));
        tv.setSingleLine(true);
        return tv;
    }

    public static Button primaryButton(Context ctx, String text, int heightDp) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setAllCaps(true);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        b.setTextColor(ON_ACCENT);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setStateListAnimator(null);
        b.setBackground(rippleBox(ctx, ACCENT, 0, 0, 10, true));
        b.setMinHeight(dp(ctx, heightDp));
        b.setMinimumHeight(dp(ctx, heightDp));
        b.setPadding(dp(ctx, 16), 0, dp(ctx, 16), 0);
        b.setGravity(Gravity.CENTER);
        return b;
    }

    public static Button secondaryButton(Context ctx, String text, int heightDp) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        b.setTextColor(TEXT_PRIMARY);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setStateListAnimator(null);
        b.setBackground(rippleBox(ctx, BG_ELEVATED, BORDER_STRONG, 1, 10, false));
        b.setMinHeight(dp(ctx, heightDp));
        b.setMinimumHeight(dp(ctx, heightDp));
        b.setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0);
        b.setGravity(Gravity.CENTER);
        return b;
    }

    public static Button dangerButton(Context ctx, String text, int heightDp) {
        Button b = secondaryButton(ctx, text, heightDp);
        b.setTextColor(DANGER_TEXT);
        b.setBackground(rippleBox(ctx, DANGER_BG, DANGER_BORDER, 1, 10, false));
        return b;
    }

    public static EditText input(Context ctx, String hint) {
        EditText et = new EditText(ctx);
        et.setHint(hint);
        et.setHintTextColor(TEXT_MUTED);
        et.setTextColor(TEXT_PRIMARY);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        et.setBackground(box(ctx, BG_INPUT, BORDER_STRONG, 1, 10));
        et.setPadding(dp(ctx, 12), dp(ctx, 11), dp(ctx, 12), dp(ctx, 11));
        et.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                v.setBackground(box(ctx, BG_INPUT, hasFocus ? ACCENT : BORDER_STRONG, 1, 10));
            }
        });
        return et;
    }

    public static View divider(Context ctx, int marginTopDp, int marginBottomDp) {
        View v = new View(ctx);
        v.setBackgroundColor(BORDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 1)));
        lp.topMargin = dp(ctx, marginTopDp);
        lp.bottomMargin = dp(ctx, marginBottomDp);
        v.setLayoutParams(lp);
        return v;
    }

    public static View spacer(Context ctx, int wDp, int hDp) {
        View v = new View(ctx);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, wDp), dp(ctx, hDp)));
        return v;
    }

    public static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    public static LinearLayout.LayoutParams matchWrapTop(Context ctx, int topDp) {
        LinearLayout.LayoutParams lp = matchWrap();
        lp.topMargin = dp(ctx, topDp);
        return lp;
    }

    public static LinearLayout.LayoutParams weightWrap(float weight) {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight);
    }
}
