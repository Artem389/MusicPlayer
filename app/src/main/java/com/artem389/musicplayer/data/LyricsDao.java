package com.artem389.musicplayer.data;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

@Dao
public interface LyricsDao {
    @Query("SELECT * FROM lyrics WHERE trackId = :trackId LIMIT 1")
    LiveData<Lyrics> observe(long trackId);

    @Query("SELECT * FROM lyrics WHERE trackId = :trackId LIMIT 1")
    Lyrics get(long trackId);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(Lyrics lyrics);

    @Query("DELETE FROM lyrics WHERE trackId = :trackId")
    void delete(long trackId);

    @Query("SELECT * FROM lyrics")
    List<Lyrics> getAllSync();
}
