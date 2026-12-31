package com.artem389.musicplayer.playback;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;

import com.artem389.musicplayer.data.Track;

import java.util.ArrayList;
import java.util.List;

public final class PlaybackHelper {
    private PlaybackHelper() {
    }

    public static List<MediaItem> toMediaItems(List<Track> tracks) {
        List<MediaItem> items = new ArrayList<>(tracks.size());
        for (Track track : tracks) {
            MediaMetadata metadata = new MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setAlbumTitle(track.album)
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
}
