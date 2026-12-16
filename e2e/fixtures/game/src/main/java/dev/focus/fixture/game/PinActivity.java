package dev.focus.fixture.game;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;

/**
 * Asks the home screen to pin a shortcut, "Level 9", as "Add to home screen" in Contacts or a
 * browser does. Android takes such a request only from an app in front, so it is asked once the
 * screen is up; the line on screen says what happened.
 */
public class PinActivity extends Activity {
    private TextView text;
    private boolean asked;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        asked = savedInstanceState != null && savedInstanceState.getBoolean("asked");
        text = new TextView(this);
        text.setTextSize(24);
        text.setGravity(Gravity.CENTER);
        setContentView(text);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (asked) return;
        asked = true;
        ShortcutManager shortcuts = getSystemService(ShortcutManager.class);
        if (shortcuts == null || !shortcuts.isRequestPinShortcutSupported()) {
            text.setText("The home screen does not take pinned shortcuts");
            return;
        }
        Intent open = new Intent(Intent.ACTION_VIEW)
                .setClass(this, BonusActivity.class)
                .putExtra(BonusActivity.EXTRA_LEVEL, "Level 9");
        ShortcutInfo level9 = new ShortcutInfo.Builder(this, "level-9")
                .setShortLabel("Level 9")
                .setIntent(open)
                .build();
        boolean sent = shortcuts.requestPinShortcut(level9, null);
        text.setText(sent ? "Asked the home screen to pin Level 9" : "The request was refused");
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("asked", asked);
    }
}
