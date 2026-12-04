package com.philot.app.inject;

import android.app.Activity;
import android.view.View;

import java.lang.reflect.Method;

/**
 * Theme switches used to rebuild MainActivity's whole view tree in place, which looks like a
 * hard cut. Fade the window out, rebuild, then fade back in.
 */
public final class UiFade {

    private static boolean busy;

    private UiFade() {
    }

    public static void toggleTheme(final Activity activity) {
        if (activity == null || busy) return;
        busy = true;
        final View decor = activity.getWindow().getDecorView();
        decor.animate().alpha(0f).setDuration(120).withEndAction(new Runnable() {
            @Override
            public void run() {
                try {
                    Method build = activity.getClass().getDeclaredMethod("buildUi");
                    build.setAccessible(true);
                    build.invoke(activity);
                    Method bars = activity.getClass().getDeclaredMethod("applySystemBars");
                    bars.setAccessible(true);
                    bars.invoke(activity);
                } catch (Throwable ignored) {
                }
                decor.setAlpha(0f);
                decor.animate().alpha(1f).setDuration(180).withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                    }
                }).start();
            }
        }).start();
    }
}
