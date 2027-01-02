package com.artem389.musicplayer.data;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "tracks",
        indices = {
                @Index(value = {"volumeName", "mediaId"}, unique = true),
                @Index(value = {"category"})
        }
)
public class Track {
    public static final int CATEGORY_MUSIC = 0;
    public static final int CATEGORY_HIDDEN = 1;
    public static final int CATEGORY_OTHER = 2;

    @PrimaryKey(autoGenerate = true)
    public long id;

    public long mediaId;
    public String volumeName;
    public String contentUri;
    public String title;
    public String artist;
    public String album;
    public long duration;
    public long dateAdded;
    public long dateModified;
    public long size;
    public String relativePath;
    public String displayName;
    public String mimeType;

    public boolean favorite;
    public int category = CATEGORY_MUSIC;
    public boolean categoryManual;
    public boolean missing;
    public boolean ignored;

    public int sortGroup;
    public String sortKey;
    public String searchText;

    public String genre;
    @ColumnInfo(defaultValue = "0")
    public int playCount;
    @ColumnInfo(defaultValue = "0")
    public int skipCount;
    @ColumnInfo(defaultValue = "0")
    public long lastPlayedAt;
    @ColumnInfo(defaultValue = "0")
    public long lastSkippedAt;

    @ColumnInfo(defaultValue = "0")
    public int heardCount;
    @ColumnInfo(defaultValue = "0")
    public long lastHeardAt;
    @ColumnInfo(defaultValue = "0")
    public boolean waveExcluded;
}
