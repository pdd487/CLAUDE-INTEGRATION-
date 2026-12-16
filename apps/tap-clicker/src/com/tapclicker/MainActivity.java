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

    /** Speed presets, in taps per second. */
    private static final int[] RATES = {5, 10, 25, 50, 100, 200};

    private TextView status;
    private Button power;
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

        TextView speedLabel = new TextView(this);
        speedLabel.setText("Speed (taps per second)");
        speedLabel.setTextSize(18);
        speedLabel.setTypeface(Typeface.DEFAULT_BOLD);
        speedLabel.setPadding(0, pad, 0, pad / 4);
        col.addView(speedLabel);

        // Two rows of three speed buttons.
        for (int row = 0; row < 2; row++) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 3; c++) {
                final int i = row * 3 + c;
                Button sb = new Button(this);
                sb.setTextSize(16);
                sb.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        prefs.edit().putInt(ClickService.KEY_MS, 1000 / RATES[i]).apply();
                        showSpeed();
                    }
                });
                r.addView(sb, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
                speedButtons[i] = sb;
            }
            col.addView(r);
        }

        TextView speedNote = new TextView(this);
        speedNote.setText("Most games count up to about 50 taps a second. If taps get missed, pick a "
                + "slower speed. Speed changes apply the next time you press START.");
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
                + "4. Press \u25B6 START. Press \u25A0 STOP to stop.\n"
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

    private void showSpeed() {
        int ms = prefs.getInt(ClickService.KEY_MS, ClickService.DEFAULT_MS);
        for (int i = 0; i < RATES.length; i++) {
            boolean selected = 1000 / RATES[i] == ms;
            speedButtons[i].setText((selected ? "\u2714 " : "") + RATES[i]);
            speedButtons[i].setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }
}
