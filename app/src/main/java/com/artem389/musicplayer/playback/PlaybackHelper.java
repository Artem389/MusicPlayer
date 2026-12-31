package com.artem389.musicplayer.playback;

import android.os.Bundle;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;

import com.artem389.musicplayer.data.Track;

import java.util.ArrayList;
import java.util.List;

public final class PlaybackHelper {
    public static final String EXTRA_WAVE = "wave";
    public static final String EXTRA_DURATION_MS = "duration_ms";

    private PlaybackHelper() {
    }

    public static List<MediaItem> toMediaItems(List<Track> tracks) {
        return toMediaItems(tracks, false);
    }

    public static List<MediaItem> toMediaItems(List<Track> tracks, boolean wave) {
        List<MediaItem> items = new ArrayList<>(tracks.size());
        for (Track track : tracks) {
            Bundle extras = new Bundle();
            extras.putBoolean(EXTRA_WAVE, wave);
            extras.putLong(EXTRA_DURATION_MS, track.duration);
            MediaMetadata metadata = new MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setAlbumTitle(track.album)
                    .setExtras(extras)
                    .build();
            MediaItem item = new MediaItem.Builder()
                    .setMediaId(String.valueOf(track.id))
                    .setUri(track.contentUri)
                    .setMediaMetadata(metadata)
                    .build();
            items.add(item);
        }
        return items;
    }

    public static boolean isWaveItem(MediaItem item) {
        return item != null
                && item.mediaMetadata != null
                && item.mediaMetadata.extras != null
                && item.mediaMetadata.extras.getBoolean(EXTRA_WAVE, false);
    }

    public static long trackId(MediaItem item) {
        if (item == null || item.mediaId == null) {
            return -1L;
        }
        try {
            return Long.parseLong(item.mediaId);
        } catch (NumberFormatException exception) {
            return -1L;
        }
    }

    public static long durationMs(MediaItem item) {
        if (item == null || item.mediaMetadata == null || item.mediaMetadata.extras == null) {
            return 0L;
        }
        return item.mediaMetadata.extras.getLong(EXTRA_DURATION_MS, 0L);
    }

    public static String formatDuration(long millis) {
        if (millis <= 0) {
            return "";
        }
        long totalSeconds = millis / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        if (hours > 0) {
            return String.format(java.util.Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(java.util.Locale.ROOT, "%d:%02d", minutes, seconds);
    }
}
