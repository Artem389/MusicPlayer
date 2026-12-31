package com.artem389.musicplayer.data;

import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "playlist_tracks",
        indices = {
                @Index(value = {"playlistId"}),
                @Index(value = {"trackId"}),
                @Index(value = {"playlistId", "trackId"}, unique = true)
        },
        foreignKeys = {
                @ForeignKey(
                        entity = Playlist.class,
                        parentColumns = "id",
                        childColumns = "playlistId",
                        onDelete = ForeignKey.CASCADE
                ),
                @ForeignKey(
                        entity = Track.class,
                        parentColumns = "id",
                        childColumns = "trackId",
                        onDelete = ForeignKey.CASCADE
                )
        }
)
public class PlaylistTrack {
    @PrimaryKey(autoGenerate = true)
    public long id;

    public long playlistId;
    public long trackId;
    public int position;
    public long addedAt;
}
