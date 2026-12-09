package org.example.spotifymixer.runtime;

import android.app.Activity;
import android.content.SharedPreferences;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;

final class SpotifyScreenText {
    private static final int VIEW_LIMIT = 2000;
    private static final class Size {
        float original;
        float applied;
    }

    private final Map<TextView, Size> sizes = new WeakHashMap<>();
    private boolean hasProfile;

    boolean hasProfile() {
        return hasProfile;
    }

    void apply(Activity activity, View root) {
        if (!"com.spotify.music.SpotifyMainActivity".equals(activity.getClass().getName())) return;
        SharedPreferences prefs = activity.getSharedPreferences(Mixer.PREFS, 0);
        float home = SpotifyUiStudio.saved(prefs, SpotifyUiStudio.Screen.HOME).scale;
        float library = SpotifyUiStudio.saved(prefs, SpotifyUiStudio.Screen.LIBRARY).scale;
        hasProfile = home != 1f || library != 1f;
        SpotifyUiStudio.Screen screen = hasProfile ? selectedScreen(root) : null;
        float scale = screen == null ? 1f : screen == SpotifyUiStudio.Screen.HOME ? home : library;
        if (scale == 1f) {
            for (Map.Entry<TextView, Size> entry : new ArrayList<>(sizes.entrySet())) {
                TextView text = entry.getKey();
                Size size = entry.getValue();
                if (text != null && text.getTextSize() == size.applied) setSize(text, size.original);
            }
            sizes.clear();
            return;
        }

        ArrayDeque<View> pending = new ArrayDeque<>();
        pending.add(root);
        for (int count = 0; count < VIEW_LIMIT && !pending.isEmpty(); count++) {
            View view = pending.remove();
            if (view instanceof TextView && !(view instanceof EditText)) scale((TextView) view, scale);
            addChildren(pending, view);
        }
    }

    private void scale(TextView text, float scale) {
        Size size = sizes.get(text);
        float current = text.getTextSize();
        if (size == null) {
            size = new Size();
            size.original = current;
            sizes.put(text, size);
        } else if (current != size.applied) {
            size.original = current;
        }
        size.applied = size.original * scale;
        if (current != size.applied) setSize(text, size.applied);
    }

    private static void setSize(TextView text, float pixels) {
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX, pixels);
    }

    private static SpotifyUiStudio.Screen selectedScreen(View root) {
        SpotifyUiStudio.Screen selected = null;
        ArrayDeque<View> pending = new ArrayDeque<>();
        pending.add(root);
        for (int count = 0; count < VIEW_LIMIT && !pending.isEmpty(); count++) {
            View view = pending.remove();
            if (!view.isShown()) continue;
            if (view.isSelected() && view.getId() != View.NO_ID) {
                try {
                    String name = view.getResources().getResourceEntryName(view.getId());
                    SpotifyUiStudio.Screen screen = null;
                    if ("navigation_home".equals(name) || "home_tab".equals(name)) screen = SpotifyUiStudio.Screen.HOME;
                    if ("navigation_your_library".equals(name) || "your_library_tab".equals(name)) screen = SpotifyUiStudio.Screen.LIBRARY;
                    if (screen != null && selected != null && selected != screen) return null;
                    if (screen != null) selected = screen;
                } catch (android.content.res.Resources.NotFoundException ignored) {
                    // Programmatically generated IDs do not identify a Spotify screen.
                }
            }
            addChildren(pending, view);
        }
        return selected;
    }

    private static void addChildren(ArrayDeque<View> pending, View view) {
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) pending.add(group.getChildAt(i));
        }
    }
}
