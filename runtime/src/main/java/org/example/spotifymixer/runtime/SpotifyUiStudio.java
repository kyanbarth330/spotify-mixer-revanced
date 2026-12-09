package org.example.spotifymixer.runtime;

import android.app.Activity;
import android.content.SharedPreferences;
import android.util.TypedValue;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import org.example.spotifymixer.ui.EnhancerPanel;


final class SpotifyUiStudio {
    enum Screen {
        HOME("Home", "Made for you", "New releases"),
        LIBRARY("Library", "Liked Songs", "Recently played"),
        PLAYER("Player", "Now playing", "Track title");

        final String label;
        final String title;
        final String subtitle;

        Screen(String label, String title, String subtitle) {
            this.label = label;
            this.title = title;
            this.subtitle = subtitle;
        }

        String key() {
            return "ui_studio_profile_" + name();
        }
    }

    enum Profile {
        DEFAULT("Spotify default", 1f, 0xff191919),
        COMPACT("Compact text", .90f, 0xff191919),
        LARGE("Large text", 1.18f, 0xff191919),
        AMOLED("AMOLED preview", 1f, 0xff000000);

        final String label;
        final float scale;
        final int background;

        Profile(String label, float scale, int background) {
            this.label = label;
            this.scale = scale;
            this.background = background;
        }
    }

    static Profile saved(SharedPreferences prefs, Screen screen) {
        try {
            return Profile.valueOf(prefs.getString(screen.key(), Profile.DEFAULT.name()));
        } catch (IllegalArgumentException invalid) {
            return Profile.DEFAULT;
        }
    }

    SpotifyUiStudio(Activity activity, LinearLayout body, SharedPreferences prefs) {
        body.setTag(ThemeStudio.ROOT_TAG);
        EnhancerPanel.label(body, "Screen appearance", 25, EnhancerPanel.WHITE, true);
        Spinner screens = picker(activity, body, "Spotify screen",
            new String[]{Screen.HOME.label, Screen.LIBRARY.label, Screen.PLAYER.label});
        Spinner profiles = picker(activity, body, "Appearance profile",
            new String[]{Profile.DEFAULT.label, Profile.COMPACT.label, Profile.LARGE.label, Profile.AMOLED.label});
        LinearLayout preview = EnhancerPanel.card(body);
        TextView title = EnhancerPanel.label(preview, "", 22, EnhancerPanel.WHITE, true);
        TextView subtitle = EnhancerPanel.label(preview, "", 15, EnhancerPanel.MUTED, false);
        TextView details = EnhancerPanel.label(body, "", 13, EnhancerPanel.MUTED, false);
        android.widget.Button apply = EnhancerPanel.button(body, "Apply to this screen", true, () -> {
            Screen screen = Screen.values()[screens.getSelectedItemPosition()];
            Profile profile = Profile.values()[profiles.getSelectedItemPosition()];
            if (!prefs.edit().putString(screen.key(), profile.name()).commit()) {
                Toast.makeText(activity, "Could not save appearance", Toast.LENGTH_SHORT).show();
                return;
            }
            ThemeRuntime.refresh(activity);
            Toast.makeText(activity, screen.label + " profile saved", Toast.LENGTH_SHORT).show();
        });
        Runnable render = () -> {
            Screen screen = Screen.values()[screens.getSelectedItemPosition()];
            Profile profile = Profile.values()[profiles.getSelectedItemPosition()];
            preview.setBackground(EnhancerPanel.surface(profile.background, 14, activity, true));
            title.setText(screen.title);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22 * profile.scale);
            subtitle.setText(screen.subtitle);
            subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15 * profile.scale);
            boolean previewOnly = screen == Screen.PLAYER || profile == Profile.AMOLED;
            apply.setText(previewOnly ? "Save preview profile" : "Apply to this screen");
            if (screen == Screen.PLAYER) {
                details.setText("Player preview. Spotify's native player layout is not yet linked.");
            } else if (profile == Profile.AMOLED) {
                details.setText("Preview only. Open Theme Studio to change supported Spotify colors.");
            } else {
                details.setText("Applies to standard Android labels when the selected Spotify tab can be identified.");
            }
        };
        listen(screens, () -> {
            profiles.setSelection(saved(prefs, Screen.values()[screens.getSelectedItemPosition()]).ordinal());
            render.run();
        });
        listen(profiles, render);
        EnhancerPanel.button(body, "Restore this screen", false, () -> {
            Screen screen = Screen.values()[screens.getSelectedItemPosition()];
            if (!prefs.edit().remove(screen.key()).commit()) {
                Toast.makeText(activity, "Could not restore appearance", Toast.LENGTH_SHORT).show();
                return;
            }
            profiles.setSelection(Profile.DEFAULT.ordinal());
            render.run();
            ThemeRuntime.refresh(activity);
        });
    }

    private static Spinner picker(Activity activity, LinearLayout parent, String label, String[] choices) {
        EnhancerPanel.label(parent, label, 14, EnhancerPanel.WHITE, true);
        Spinner spinner = new Spinner(new android.view.ContextThemeWrapper(activity, android.R.style.Theme_Material));
        spinner.setContentDescription(label);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(spinner.getContext(), android.R.layout.simple_spinner_item, choices);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        parent.addView(spinner, new LinearLayout.LayoutParams(-1, EnhancerPanel.dp(activity, 48)));
        return spinner;
    }

    private static void listen(Spinner spinner, Runnable change) {
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                change.run();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }
}
