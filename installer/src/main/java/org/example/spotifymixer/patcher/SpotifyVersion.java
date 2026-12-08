package org.example.spotifymixer.patcher;

import java.util.regex.Pattern;

final class SpotifyVersion {
    private static final Pattern VERSION_NAME = Pattern.compile("[0-9]+(?:\\.[0-9]+){3}");
    private static final String[] REFERENCE = "9.1.90.2270".split("\\.");

    static String describe(String version) {
        if (version == null || !VERSION_NAME.matcher(version).matches()) {
            return "Spotify-pakket gevonden. Versieformaat onbekend.";
        }

        String[] parts = version.split("\\.");
        for (int i = 0; i < REFERENCE.length; i++) {
            // Compare decimal components without integer overflow.
            String part = parts[i].replaceFirst("^0+(?!$)", "");
            String reference = REFERENCE[i];
            int order = Integer.compare(part.length(), reference.length());
            if (order == 0) order = part.compareTo(reference);
            if (order < 0) return "Spotify-versie ouder dan de onderzochte versie 9.1.90.2270.";
            if (order > 0) return "Nieuwere Spotify-versie herkend. Patchcompatibiliteit niet vastgesteld.";
        }
        return "Onderzochte Spotify-versie herkend. UI-patchmotor nog niet geïmplementeerd.";
    }

    private SpotifyVersion() {}
}
