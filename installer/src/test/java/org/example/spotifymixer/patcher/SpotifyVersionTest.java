package org.example.spotifymixer.patcher;

public final class SpotifyVersionTest {
    public static void main(String[] args) {
        expectPrefix("9.1.90.227", "Spotify-versie ouder");
        expectPrefix("9.1.90.2269", "Spotify-versie ouder");
        expectPrefix("9.1.90.2270", "Onderzochte Spotify-versie");
        expectPrefix("9.1.90.2271", "Nieuwere Spotify-versie");
        expectPrefix("9.1.100.1", "Nieuwere Spotify-versie");
        expectPrefix("9.10.0.0", "Nieuwere Spotify-versie");
        expectPrefix("10.0.0.0", "Nieuwere Spotify-versie");
        expectPrefix("009.1.90.2270", "Onderzochte Spotify-versie");
        expectPrefix("9.1.90.99999999999999999999", "Nieuwere Spotify-versie");
        expectPrefix("9.1.90.2271-beta", "Spotify-pakket gevonden");
        expectPrefix(null, "Spotify-pakket gevonden");
    }

    private static void expectPrefix(String version, String expected) {
        String actual = SpotifyVersion.describe(version);
        if (!actual.startsWith(expected)) {
            throw new AssertionError("Unexpected result for " + version + ": " + actual);
        }
    }
}
