package dev.focus.fixture.game;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;

/** Where Dummy Game's shortcuts lead: one line naming the shortcut, so a test can tell it from the app. */
public class BonusActivity extends Activity {
    static final String EXTRA_LEVEL = "level";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String level = getIntent().getStringExtra(EXTRA_LEVEL);
        TextView text = new TextView(this);
        text.setText("Dummy Game: " + (level != null ? level : "Bonus level") + " is open");
        text.setTextSize(24);
        text.setGravity(Gravity.CENTER);
        setContentView(text);
    }
}
