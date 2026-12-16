package com.tapclicker;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Setup screen: turn the clicker on/off and pick a speed. Not needed while clicking. */
public class MainActivity extends Activity {

    /** Presets: fingers pressed together on the spot, and taps per second for each finger. */
    private static final int[] FINGERS = {1, 2, 3, 5, 10};
    private static final int[] RATES = {10, 25, 50, 100, 200, 500};

    private TextView status, total;
    private Button power;
    private final Button[] fingerButtons = new Button[FINGERS.length];
    private final Button[] speedButtons = new Button[RATES.length];
    private SharedPreferences prefs;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences(ClickService.PREFS, MODE_PRIVATE);
        float d = getResources().getDisplayMetrics().density;
        int pad = (int) (20 * d);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("TapClicker");
        title.setTextSize(28);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(title);

        status = new TextView(this);
        status.setTextSize(18);
        status.setPadding(0, pad / 2, 0, pad / 2);
        col.addView(status);

        power = new Button(this);
        power.setTextSize(18);
        power.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }
        });
        col.addView(power);

        col.addView(heading("Fingers (all tap the same spot at once)", pad));
        col.addView(row(FINGERS, fingerButtons, ClickService.KEY_FINGERS, false));

        col.addView(heading("Taps per second, per finger", pad));
        col.addView(row(RATES, speedButtons, ClickService.KEY_MS, true));

        total = new TextView(this);
        total.setTextSize(18);
        total.setTypeface(Typeface.DEFAULT_BOLD);
        total.setPadding(0, pad / 2, 0, 0);
        col.addView(total);

        TextView speedNote = new TextView(this);
        speedNote.setText("More fingers is the fastest way up: most games count every finger, "
                + "but only see about 60 taps per second from one finger. If a game misses taps, "
                + "use fewer fingers or a lower speed. Changes apply the next time you press START.");
        speedNote.setPadding(0, pad / 4, 0, 0);
        col.addView(speedNote);

        TextView howLabel = new TextView(this);
        howLabel.setText("How to use");
        howLabel.setTextSize(18);
        howLabel.setTypeface(Typeface.DEFAULT_BOLD);
        howLabel.setPadding(0, pad, 0, pad / 4);
        col.addView(howLabel);

        TextView how = new TextView(this);
        how.setTextSize(16);
        how.setText(
                "1. Tap the button above, find TapClicker in the list, and switch it ON.\n"
                + "2. Go to your game. You'll see a yellow \u2295 target and a "
                + "\u25B6 START  \u2715 bar.\n"
                + "3. Drag the \u2295 target onto the spot you want tapped.\n"
                + "4. Press \u25B6 START. The target disappears while clicking (less work for your phone). "
                + "Press \u25A0 STOP to stop; the target comes back.\n"
                + "5. Press \u2715 to close TapClicker. Come back here to turn it on again.\n\n"
                + "Drag the bar to move it out of the way.");
        col.addView(how);

        TextView restricted = new TextView(this);
        restricted.setPadding(0, pad, 0, 0);
        restricted.setText("Can't switch it on (greyed out / \"Restricted setting\")? Open phone "
                + "Settings \u2192 Apps \u2192 TapClicker \u2192 \u22EE menu (top right) \u2192 "
                + "\"Allow restricted settings\". Then try again.");
        col.addView(restricted);

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(col);
        setContentView(scroll);
        showSpeed();
    }

    @Override protected void onResume() {
        super.onResume();
        String on = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        boolean enabled = on != null && on.contains(getPackageName() + "/");
        status.setText(enabled
                ? "\u2705 ON \u2014 go to your game and use the floating bar."
                : "\u26AA OFF");
        power.setText(enabled ? "Turn TapClicker OFF" : "Turn TapClicker ON");
    }

    private TextView heading(String text, int pad) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(18);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, pad, 0, pad / 4);
        return t;
    }

    /** A row of preset buttons. For speeds the saved value is milliseconds between taps. */
    private LinearLayout row(final int[] values, Button[] out, final String key, final boolean isRate) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < values.length; i++) {
            final int v = values[i];
            Button btn = new Button(this);
            btn.setTextSize(15);
            btn.setPadding(0, 0, 0, 0);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    prefs.edit().putInt(key, isRate ? 1000 / v : v).apply();
                    showSpeed();
                }
            });
            r.addView(btn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            out[i] = btn;
        }
        return r;
    }

    private void showSpeed() {
        int ms = prefs.getInt(ClickService.KEY_MS, ClickService.DEFAULT_MS);
        int fingers = prefs.getInt(ClickService.KEY_FINGERS, ClickService.DEFAULT_FINGERS);
        mark(fingerButtons, FINGERS, fingers, false);
        mark(speedButtons, RATES, ms, true);
        int rate = 1000 / ms;
        total.setText("Total: " + fingers + " \u00D7 " + rate + " = up to " + (fingers * rate)
                + " taps per second");
    }

    private static void mark(Button[] buttons, int[] values, int saved, boolean isRate) {
        for (int i = 0; i < values.length; i++) {
            boolean selected = (isRate ? 1000 / values[i] : values[i]) == saved;
            buttons[i].setText(selected ? "[" + values[i] + "]" : String.valueOf(values[i]));
            buttons[i].setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }
}
