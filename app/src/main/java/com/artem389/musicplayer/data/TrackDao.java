package com.artem389.musicplayer.data;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

@Dao
public interface TrackDao {

    @Query("SELECT * FROM tracks " +
            "WHERE missing = 0 AND ignored = 0 AND category = :category " +
            "ORDER BY sortGroup ASC, sortKey COLLATE NOCASE ASC")
    LiveData<List<Track>> observeByCategory(int category);

    @Query("SELECT * FROM tracks WHERE missing = 0 AND ignored = 0 AND category = :category " +
            "AND (:favoritesOnly = 0 OR favorite = 1) " +
            "AND (:author = '' OR artist = :author) " +
            "AND (CASE WHEN :dateField = 0 THEN dateAdded ELSE dateModified END) >= :dateFrom " +
            "AND (CASE WHEN :dateField = 0 THEN dateAdded ELSE dateModified END) <= :dateTo " +
            "AND (:search = '' OR searchText LIKE '%' || :search || '%') " +
            "ORDER BY CASE :sortMode " +
            "WHEN 0 THEN sortGroup " +
            "WHEN 1 THEN CASE sortGroup WHEN 2 THEN 0 WHEN 1 THEN 1 ELSE 2 END " +
            "WHEN 2 THEN CASE sortGroup WHEN 1 THEN 0 WHEN 2 THEN 1 ELSE 2 END " +
            "WHEN 3 THEN -dateAdded " +
            "WHEN 4 THEN -dateModified " +
            "WHEN 5 THEN dateAdded " +
            "WHEN 6 THEN dateModified " +
            "ELSE sortGroup END ASC, sortKey COLLATE NOCASE ASC")
    LiveData<List<Track>> observeFiltered(
            int category,
            int favoritesOnly,
            String author,
            int dateField,
            long dateFrom,
            long dateTo,
            String search,
            int sortMode
    );

    @Query("SELECT tracks.* FROM tracks " +
            "INNER JOIN tracks_fts ON tracks.id = tracks_fts.rowid " +
            "WHERE tracks.missing = 0 AND tracks.ignored = 0 AND tracks.category = :category " +
            "AND (:favoritesOnly = 0 OR tracks.favorite = 1) " +
            "AND (:author = '' OR tracks.artist = :author) " +
            "AND (CASE WHEN :dateField = 0 THEN tracks.dateAdded ELSE tracks.dateModified END) >= :dateFrom " +
            "AND (CASE WHEN :dateField = 0 THEN tracks.dateAdded ELSE tracks.dateModified END) <= :dateTo " +
            "AND tracks_fts MATCH :ftsQuery " +
            "ORDER BY CASE :sortMode " +
            "WHEN 0 THEN tracks.sortGroup " +
            "WHEN 1 THEN CASE tracks.sortGroup WHEN 2 THEN 0 WHEN 1 THEN 1 ELSE 2 END " +
            "WHEN 2 THEN CASE tracks.sortGroup WHEN 1 THEN 0 WHEN 2 THEN 1 ELSE 2 END " +
            "WHEN 3 THEN -tracks.dateAdded " +
            "WHEN 4 THEN -tracks.dateModified " +
            "WHEN 5 THEN tracks.dateAdded " +
            "WHEN 6 THEN tracks.dateModified " +
            "ELSE tracks.sortGroup END ASC, tracks.sortKey COLLATE NOCASE ASC")
    LiveData<List<Track>> observeFilteredFts(
            int category,
            int favoritesOnly,
            String author,
            int dateField,
            long dateFrom,
            long dateTo,
            String ftsQuery,
            int sortMode
    );

    @Query("SELECT DISTINCT artist FROM tracks " +
            "WHERE missing = 0 AND ignored = 0 AND artist != '' " +
            "AND artist != 'Неизвестный исполнитель' ORDER BY artist COLLATE NOCASE")
    LiveData<List<String>> observeAuthors();

    @Query("SELECT COUNT(*) FROM tracks " +
            "WHERE missing = 0 AND ignored = 0 AND category = :category")
    LiveData<Integer> observeCount(int category);

    @Query("SELECT COUNT(*) FROM tracks WHERE missing = 0 AND ignored = 0")
    LiveData<Integer> observeTotal();

    @Query("SELECT * FROM tracks")
    List<Track> getAllSync();

    @Query("SELECT * FROM tracks WHERE missing = 0 AND ignored = 0 AND category = :category " +
            "ORDER BY id ASC")
    List<Track> getByCategorySync(int category);

    @Query("UPDATE tracks SET playCount = playCount + 1, lastPlayedAt = :time WHERE id = :id")
    void recordPlay(long id, long time);

    @Query("UPDATE tracks SET skipCount = skipCount + 1, lastSkippedAt = :time WHERE id = :id")
    void recordSkip(long id, long time);

    @Query("UPDATE tracks SET heardCount = heardCount + 1, lastHeardAt = :time WHERE id = :id")
    void recordHeard(long id, long time);

    @Query("UPDATE tracks SET waveExcluded = :excluded WHERE id = :id")
    void setWaveExcluded(long id, boolean excluded);

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    Track getById(long id);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insert(Track track);

    @Update
    void update(Track track);

    @Update
    void updateAll(List<Track> tracks);

    @Query("UPDATE tracks SET favorite = :favorite WHERE id = :id")
    void setFavorite(long id, boolean favorite);

    @Query("UPDATE tracks SET category = :category, categoryManual = 1 WHERE id = :id")
    void setCategory(long id, int category);

    @Query("DELETE FROM tracks WHERE id = :id")
    void deleteById(long id);
}
