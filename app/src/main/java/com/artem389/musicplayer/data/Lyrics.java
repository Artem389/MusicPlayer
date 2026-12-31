package com.artem389.musicplayer.data;

import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "lyrics",
        foreignKeys = @ForeignKey(
                entity = Track.class,
                parentColumns = "id",
                childColumns = "trackId",
                onDelete = ForeignKey.CASCADE
        )
)
public class Lyrics {
    @PrimaryKey
    public long trackId;

    public String source;
    public String plainText;
    public String syncedText;
    public long lrclibId;
    public long updatedAt;
}
