package com.philot.app.inject;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Injected from MainActivity.onCreate (via smali). Puts the "免root安装" entry into the
 * home page action row (next to 刷新状态 / 打开 Phigros). Falls back to a floating pill
 * only when the home page layout cannot be found.
 */
public final class Entry {

    private Entry() {
    }

    public static void attach(Activity activity) {
        try {
            ViewGroup content = activity.findViewById(android.R.id.content);
            if (content == null) return;
            if (content.findViewWithTag("philot-inject-entry") != null) return;
            final Palette palette = Palette.load(activity);
            tryHome(activity, content, palette, 0);
        } catch (Throwable ignored) {
        }
    }

    private static void tryHome(final Activity activity, final ViewGroup content,
                                final Palette palette, final int attempt) {
        content.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    TextView open = findText(content, "打开 Phigros");
                    if (open != null && open.getParent() instanceof LinearLayout) {
                        LinearLayout row = (LinearLayout) open.getParent();
                        if (row.findViewWithTag("philot-inject-home") == null) {
                            TextView button = new TextView(activity);
                            button.setTag("philot-inject-home");
                            button.setText("免root安装");
                            button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                            button.setTextColor(palette.onAccent);
                            button.setGravity(Gravity.CENTER);
                            button.setClickable(true);
                            GradientDrawable bg = new GradientDrawable();
                            bg.setColor(palette.accent);
                            bg.setCornerRadius(dp(activity, 16));
                            button.setBackground(bg);
                            button.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    openInject(activity);
                                }
                            });
                            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                                    0, dp(activity, 44), 1f);
                            lp.leftMargin = dp(activity, 10);
                            row.addView(button, lp);
                        }
                        return;
                    }
                    if (attempt < 12) {
                        tryHome(activity, content, palette, attempt + 1);
                        return;
                    }
                    addFloating(activity, content, palette);
                } catch (Throwable ignored) {
                }
            }
        }, attempt == 0 ? 200 : 150);
    }

    private static TextView findText(View root, String want) {
        if (root instanceof TextView) {
            CharSequence text = ((TextView) root).getText();
            if (text != null && want.contentEquals(text)) return (TextView) root;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = findText(group.getChildAt(i), want);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void addFloating(Activity activity, ViewGroup content, Palette palette) {
        if (content.findViewWithTag("philot-inject-entry") != null) return;
        TextView pill = new TextView(activity);
        pill.setTag("philot-inject-entry");
        pill.setText("免root安装");
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        pill.setTextColor(palette.onAccent);
        pill.setGravity(Gravity.CENTER);
        int padH = dp(activity, 16);
        int padV = dp(activity, 8);
        pill.setPadding(padH, padV, padH, padV);
        pill.setElevation(dp(activity, 8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(palette.accent);
        bg.setCornerRadius(dp(activity, 24));
        pill.setBackground(bg);
        pill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openInject(activity);
            }
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        int margin = dp(activity, 18);
        lp.setMargins(margin, margin, margin, margin);
        if (content instanceof FrameLayout) {
            content.addView(pill, lp);
        } else {
            content.addView(pill);
        }
    }

    private static void openInject(Activity activity) {
        try {
            Intent intent = new Intent();
            intent.setClassName(activity, "com.philot.app.inject.InjectActivity");
            activity.startActivity(intent);
        } catch (Throwable ignored) {
        }
    }

    private static int dp(Activity activity, int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                activity.getResources().getDisplayMetrics());
    }
}
