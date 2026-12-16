package com.tapclicker;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Settings screen only: pick the speed and jump to Accessibility settings. Not needed while clicking. */
public class MainActivity extends Activity {

    private TextView status, rate;
    private EditText msField;
    private SharedPreferences prefs;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences(ClickService.PREFS, MODE_PRIVATE);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("TapClicker");
        title.setTextSize(26);
        col.addView(title);

        status = new TextView(this);
        status.setTextSize(16);
        status.setPadding(0, pad / 2, 0, pad);
        col.addView(status);

        TextView label = new TextView(this);
        label.setText("Time between taps (milliseconds, " + ClickService.MIN_MS + "\u2013" + ClickService.MAX_MS + "):");
        col.addView(label);

        msField = new EditText(this);
        msField.setInputType(InputType.TYPE_CLASS_NUMBER);
        msField.setText(String.valueOf(prefs.getInt(ClickService.KEY_MS, ClickService.DEFAULT_MS)));
        col.addView(msField);

        rate = new TextView(this);
        col.addView(rate);

        Button save = new Button(this);
        save.setText("Save speed");
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { save(); }
        });
        col.addView(save);

        Button settings = new Button(this);
        settings.setText("Open Accessibility settings");
        settings.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }
        });
        col.addView(settings);

        TextView help = new TextView(this);
        help.setPadding(0, pad, 0, 0);
        help.setText(
                "HOW TO USE\n"
                + "1. Tap \"Open Accessibility settings\", find TapClicker (sometimes under "
                + "\"Installed apps\" or \"Downloaded apps\") and turn it on.\n"
                + "2. A blue \u25B6 button appears on screen.\n"
                + "3. Drag the button onto the spot you want tapped. Its center is the tap spot.\n"
                + "4. Tap it to start. It jumps to the side of the screen, turns red \u25A0, and taps "
                + "where it was sitting.\n"
                + "5. Tap \u25A0 to stop. It jumps back onto the spot.\n"
                + "6. Hold the button for 1 second to turn TapClicker fully off.\n\n"
                + "Speed changes apply the next time you press \u25B6.\n\n"
                + "If the switch is greyed out (\"Restricted setting\"): go to Settings \u2192 Apps "
                + "\u2192 TapClicker \u2192 \u22EE menu (top right) \u2192 \"Allow restricted settings\", "
                + "then try again.\n\n"
                + "If the game misses taps, raise the time between taps (try 20\u201350 ms). "
                + "Many games only count one tap per screen frame (about 60 per second).");
        col.addView(help);

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(col);
        setContentView(scroll);
        showRate();
    }

    @Override protected void onResume() {
        super.onResume();
        String on = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        boolean enabled = on != null && on.contains(getPackageName() + "/");
        status.setText(enabled
                ? "\u2705 TapClicker is ON. Use the floating button."
                : "\u26AA TapClicker is OFF. Turn it on in Accessibility settings.");
    }

    private void save() {
        int ms;
        try {
            ms = Integer.parseInt(msField.getText().toString().trim());
        } catch (NumberFormatException e) {
            ms = ClickService.DEFAULT_MS;
        }
        ms = Math.max(ClickService.MIN_MS, Math.min(ClickService.MAX_MS, ms));
        prefs.edit().putInt(ClickService.KEY_MS, ms).apply();
        msField.setText(String.valueOf(ms));
        showRate();
    }

    private void showRate() {
        int ms = prefs.getInt(ClickService.KEY_MS, ClickService.DEFAULT_MS);
        rate.setText("Saved: " + ms + " ms = about " + (1000 / ms) + " taps per second");
    }
}
