package com.artem389.musicplayer.data;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Fts4;
import androidx.room.FtsOptions;
import androidx.room.PrimaryKey;

@Fts4(contentEntity = Track.class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "tracks_fts")
public class TrackFts {
    @PrimaryKey
    @ColumnInfo(name = "rowid")
    public int rowId;
    public String searchText;
}
