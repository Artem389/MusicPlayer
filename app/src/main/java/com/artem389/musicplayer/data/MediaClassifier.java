package com.artem389.musicplayer.data;

import java.util.Locale;

public final class MediaClassifier {
    private MediaClassifier() {
    }

    public static int classify(
            String title,
            String artist,
            String album,
            String displayName,
            long duration,
            boolean isMusic,
            boolean isRingtone,
            boolean isAlarm,
            boolean isNotification
    ) {
        if (isRingtone || isAlarm || isNotification) {
            return Track.CATEGORY_OTHER;
        }

        boolean knownArtist = hasKnownArtist(artist);
        boolean hasLetters = hasLetter(title) || hasLetter(displayName);
        boolean looksLikeRecording = looksLikeRecordingName(displayName);

        if (!isMusic && !knownArtist && (album == null || album.trim().isEmpty())) {
            return Track.CATEGORY_OTHER;
        }

        if (!hasLetters && !knownArtist) {
            return Track.CATEGORY_OTHER;
        }

        if (duration > 0 && duration < 5_000 && !knownArtist) {
            return Track.CATEGORY_OTHER;
        }

        if (looksLikeRecording && !knownArtist) {
            return Track.CATEGORY_OTHER;
        }

        return Track.CATEGORY_MUSIC;
    }

    public static boolean hasKnownArtist(String artist) {
        if (artist == null) {
            return false;
        }
        String value = artist.trim().toLowerCase(Locale.ROOT);
        return !value.isEmpty()
                && !"<unknown>".equals(value)
                && !"unknown".equals(value)
                && !"неизвестный исполнитель".equals(value);
    }

    public static boolean hasLetter(String value) {
        if (value == null) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (Character.isLetter(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static boolean looksLikeRecordingName(String displayName) {
        if (displayName == null) {
            return false;
        }
        String name = displayName.toLowerCase(Locale.ROOT);
        return name.startsWith("rec_")
                || name.startsWith("rec-")
                || name.startsWith("record")
                || name.startsWith("voice")
                || name.startsWith("call")
                || name.startsWith("audio_")
                || name.contains("запись")
                || name.contains("голос")
                || name.contains("диктофон");
    }
}
