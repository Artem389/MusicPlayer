package com.artem389.musicplayer.data;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

@Dao
public interface PlaylistDao {

    @Query("SELECT playlists.*, " +
            "(SELECT COUNT(*) FROM playlist_tracks WHERE playlist_tracks.playlistId = playlists.id) AS trackCount " +
            "FROM playlists ORDER BY playlists.name COLLATE NOCASE")
    LiveData<List<PlaylistWithCount>> observePlaylists();

    @Query("SELECT * FROM playlists ORDER BY name COLLATE NOCASE")
    LiveData<List<Playlist>> observePlaylistList();

    @Query("SELECT * FROM playlists ORDER BY name COLLATE NOCASE")
    List<Playlist> getAllSync();

    @Query("SELECT * FROM playlists WHERE name = :name LIMIT 1")
    Playlist getByNameSync(String name);

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY position ASC")
    List<PlaylistTrack> getTracksForPlaylistSync(long playlistId);

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    Playlist getById(long playlistId);

    @Insert
    long insert(Playlist playlist);

    @Query("UPDATE playlists SET name = :name, updatedAt = :updatedAt WHERE id = :playlistId")
    void rename(long playlistId, String name, long updatedAt);

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    void delete(long playlistId);

    @Query("SELECT MAX(position) FROM playlist_tracks WHERE playlistId = :playlistId")
    Integer getMaxPosition(long playlistId);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insertTrack(PlaylistTrack playlistTrack);

    @Query("SELECT COUNT(*) FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    int countTrack(long playlistId, long trackId);

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    void removeTrack(long playlistId, long trackId);

    @Query("UPDATE playlist_tracks SET position = :position " +
            "WHERE playlistId = :playlistId AND trackId = :trackId")
    void updatePosition(long playlistId, long trackId, int position);

    @Query("UPDATE playlists SET updatedAt = :updatedAt WHERE id = :playlistId")
    void touch(long playlistId, long updatedAt);

    @Query("SELECT t.* FROM tracks t " +
            "INNER JOIN playlist_tracks pt ON t.id = pt.trackId " +
            "WHERE pt.playlistId = :playlistId AND t.missing = 0 AND t.ignored = 0 " +
            "ORDER BY pt.position ASC, pt.id ASC")
    LiveData<List<Track>> observeTracks(long playlistId);
}
