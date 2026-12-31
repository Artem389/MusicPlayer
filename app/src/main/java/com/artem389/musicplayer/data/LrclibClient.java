package com.artem389.musicplayer.data;

import com.artem389.musicplayer.BuildConfig;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public final class LrclibClient {
    private static final String BASE_URL = "https://lrclib.net";
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 20_000;

    private LrclibClient() {
    }

    public static Lyrics fetch(Track track) throws IOException, JSONException {
        if (track == null || track.title == null || track.title.trim().isEmpty()) {
            return null;
        }
        boolean preferCyrillic = containsCyrillic(track.title)
                || containsCyrillic(track.album)
                || containsCyrillic(track.artist);
        Lyrics exact = fromJson(requestExact(track));
        if (exact != null && (!preferCyrillic || hasCyrillicLyrics(exact))) {
            return exact;
        }
        JSONArray results = search(track);
        Lyrics fallback = exact;
        if (results == null) {
            return fallback;
        }
        for (int i = 0; i < results.length(); i++) {
            Lyrics lyrics = fromJson(results.optJSONObject(i));
            if (lyrics == null) {
                continue;
            }
            if (!preferCyrillic || hasCyrillicLyrics(lyrics)) {
                return lyrics;
            }
            if (fallback == null) {
                fallback = lyrics;
            }
        }
        return fallback;
    }

    private static boolean hasCyrillicLyrics(Lyrics lyrics) {
        if (lyrics == null) {
            return false;
        }
        if (containsCyrillic(lyrics.plainText)) {
            return true;
        }
        // LRC-заголовки [ti:...] тоже бывают кириллицей, их язык ни о чём не говорит.
        return containsCyrillic(LrcParser.toPlainText(lyrics.syncedText));
    }

    private static boolean containsCyrillic(String value) {
        if (value == null) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            Character.UnicodeScript script = Character.UnicodeScript.of(value.charAt(i));
            if (script == Character.UnicodeScript.CYRILLIC) {
                return true;
            }
        }
        return false;
    }

    private static JSONObject requestExact(Track track) throws IOException, JSONException {
        if (!MediaClassifier.hasKnownArtist(track.artist) || track.duration <= 0) {
            return null;
        }
        StringBuilder url = new StringBuilder(BASE_URL).append("/api/get?");
        appendParam(url, "track_name", track.title);
        appendParam(url, "artist_name", track.artist);
        if (track.album != null && !track.album.trim().isEmpty()) {
            appendParam(url, "album_name", track.album);
        }
        appendParam(url, "duration", String.valueOf(Math.round(track.duration / 1000.0)));

        HttpURLConnection connection = open(url.toString());
        try {
            int code = connection.getResponseCode();
            if (code == 404 || code == 400) {
                return null;
            }
            if (code == 429) {
                throw new IOException("LRCLIB временно ограничил запросы");
            }
            if (code != 200) {
                throw new IOException("LRCLIB вернул HTTP " + code);
            }
            return new JSONObject(readAll(connection.getInputStream()));
        } finally {
            connection.disconnect();
        }
    }

    private static JSONArray search(Track track) throws IOException, JSONException {
        StringBuilder url = new StringBuilder(BASE_URL).append("/api/search?");
        appendParam(url, "track_name", track.title);
        if (MediaClassifier.hasKnownArtist(track.artist)) {
            appendParam(url, "artist_name", track.artist);
        }
        HttpURLConnection connection = open(url.toString());
        try {
            int code = connection.getResponseCode();
            if (code == 404 || code == 400) {
                return null;
            }
            if (code == 429) {
                throw new IOException("LRCLIB временно ограничил запросы");
            }
            if (code != 200) {
                throw new IOException("LRCLIB вернул HTTP " + code);
            }
            return new JSONArray(readAll(connection.getInputStream()));
        } finally {
            connection.disconnect();
        }
    }

    private static Lyrics fromJson(JSONObject json) {
        if (json == null) {
            return null;
        }
        String plain = json.optString("plainLyrics", "");
        String synced = json.optString("syncedLyrics", "");
        if ((plain == null || plain.trim().isEmpty())
                && (synced == null || synced.trim().isEmpty())) {
            return null;
        }
        Lyrics lyrics = new Lyrics();
        lyrics.source = "lrclib";
        lyrics.lrclibId = json.optLong("id", 0L);
        lyrics.syncedText = synced == null ? "" : synced;
        lyrics.plainText = plain == null || plain.trim().isEmpty()
                ? LrcParser.toPlainText(synced)
                : plain;
        lyrics.updatedAt = System.currentTimeMillis();
        return lyrics;
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestProperty(
                "User-Agent",
                "MusicPlayer/" + BuildConfig.VERSION_NAME
                        + " (https://github.com/Artem389/MusicPlayer)"
        );
        connection.setRequestProperty("Accept", "application/json");
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setInstanceFollowRedirects(true);
        return connection;
    }

    private static void appendParam(StringBuilder url, String name, String value)
            throws IOException {
        if (url.charAt(url.length() - 1) != '?' && url.charAt(url.length() - 1) != '&') {
            url.append('&');
        }
        url.append(name).append('=')
                .append(URLEncoder.encode(value, StandardCharsets.UTF_8.name()));
    }

    private static String readAll(InputStream in) throws IOException {
        try (InputStream input = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }
}
