package com.artem389.musicplayer.data;

import androidx.room.Embedded;

public class PlaylistWithCount {
    @Embedded
    public Playlist playlist;

    public int trackCount;
}
