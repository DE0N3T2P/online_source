package com.philot.app.inject;

import android.app.Activity;

/** Posts the game's back action to the UI thread (used to leave a match). */
public final class GameNav {

    private GameNav() {
    }

    public static void back(final Activity activity) {
        if (activity == null) return;
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    activity.onBackPressed();
                } catch (Throwable ignored) {
                }
            }
        });
    }
}
