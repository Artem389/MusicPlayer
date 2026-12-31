package com.artem389.musicplayer.data;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class SettingsRepository {
    private static final String PREFS = "music_player_settings";
    private static final String KEY_IGNORED_EXTENSIONS = "ignored_extensions";
    private static final String KEY_MOVE_TO_OTHER_PATTERN = "move_to_other_pattern";
    private static final String KEY_NOTIFICATION_TIMEOUT = "notification_timeout_minutes";
    private static final String KEY_LAST_NOTIFIED_UPDATE = "last_notified_update";

    private final SharedPreferences preferences;

    public SettingsRepository(Context context) {
        preferences = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public Set<String> getIgnoredExtensions() {
        Set<String> stored = preferences.getStringSet(KEY_IGNORED_EXTENSIONS, Collections.emptySet());
        if (stored == null || stored.isEmpty()) {
            return Collections.emptySet();
        }
        return new HashSet<>(stored);
    }

    public String getIgnoredExtensionsCsv() {
        Set<String> values = getIgnoredExtensions();
        if (values.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (String value : values) {
            if (builder.length() > 0) {
                builder.append(", ");
            }
            builder.append(value);
        }
        return builder.toString();
    }

    public void setIgnoredExtensions(String raw) {
        Set<String> values = new HashSet<>();
        if (raw != null) {
            String[] parts = raw.split("[,;\\s]+");
            for (String part : parts) {
                String extension = part.trim().toLowerCase(Locale.ROOT);
                while (extension.startsWith(".")) {
                    extension = extension.substring(1);
                }
                if (!extension.isEmpty() && extension.matches("[a-z0-9]+")) {
                    values.add(extension);
                }
            }
        }
        preferences.edit().putStringSet(KEY_IGNORED_EXTENSIONS, values).apply();
    }

    public String getMoveToOtherPattern() {
        String value = preferences.getString(KEY_MOVE_TO_OTHER_PATTERN, "");
        return value == null ? "" : value.trim();
    }

    public void setMoveToOtherPattern(String pattern) {
        preferences.edit().putString(
                KEY_MOVE_TO_OTHER_PATTERN,
                pattern == null ? "" : pattern.trim()
        ).apply();
    }

    public int getNotificationTimeoutMinutes() {
        return preferences.getInt(KEY_NOTIFICATION_TIMEOUT, 0);
    }

    public void setNotificationTimeoutMinutes(int minutes) {
        preferences.edit().putInt(KEY_NOTIFICATION_TIMEOUT, Math.max(0, minutes)).apply();
    }

    public String getLastNotifiedUpdate() {
        String value = preferences.getString(KEY_LAST_NOTIFIED_UPDATE, "");
        return value == null ? "" : value;
    }

    public void setLastNotifiedUpdate(String version) {
        preferences.edit().putString(KEY_LAST_NOTIFIED_UPDATE, version == null ? "" : version)
                .apply();
    }
}
