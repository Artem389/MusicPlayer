package com.artem389.musicplayer.data;

import android.content.Context;

import androidx.lifecycle.LiveData;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PlaylistRepository {
    private final AppDatabase database;
    private final PlaylistDao playlistDao;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    public PlaylistRepository(Context context) {
        database = AppDatabase.getInstance(context.getApplicationContext());
        playlistDao = database.playlistDao();
    }

    public LiveData<List<PlaylistWithCount>> observePlaylists() {
        return playlistDao.observePlaylists();
    }

    public LiveData<List<Playlist>> observePlaylistList() {
        return playlistDao.observePlaylistList();
    }

    public LiveData<List<Track>> observeTracks(long playlistId) {
        return playlistDao.observeTracks(playlistId);
    }

    public void createPlaylist(String name) {
        if (name == null || name.trim().isEmpty()) {
            return;
        }
        executor.execute(() -> {
            long now = System.currentTimeMillis();
            Playlist playlist = new Playlist();
            playlist.name = name.trim();
            playlist.createdAt = now;
            playlist.updatedAt = now;
            playlistDao.insert(playlist);
        });
    }

    public void deletePlaylist(long playlistId) {
        executor.execute(() -> playlistDao.delete(playlistId));
    }

    public void renamePlaylist(long playlistId, String name) {
        if (name == null || name.trim().isEmpty()) {
            return;
        }
        executor.execute(() -> playlistDao.rename(
                playlistId,
                name.trim(),
                System.currentTimeMillis()
        ));
    }

    public void addTrack(long playlistId, long trackId) {
        executor.execute(() -> database.runInTransaction(() -> {
            if (playlistDao.countTrack(playlistId, trackId) > 0) {
                return;
            }
            Integer maxPosition = playlistDao.getMaxPosition(playlistId);
            PlaylistTrack playlistTrack = new PlaylistTrack();
            playlistTrack.playlistId = playlistId;
            playlistTrack.trackId = trackId;
            playlistTrack.position = maxPosition == null ? 0 : maxPosition + 1;
            playlistTrack.addedAt = System.currentTimeMillis();
            playlistDao.insertTrack(playlistTrack);
            playlistDao.touch(playlistId, System.currentTimeMillis());
        }));
    }

    public void removeTrack(long playlistId, long trackId) {
        executor.execute(() -> {
            playlistDao.removeTrack(playlistId, trackId);
            playlistDao.touch(playlistId, System.currentTimeMillis());
        });
    }

    public void reorderTracks(long playlistId, List<Long> trackIds) {
        if (trackIds == null || trackIds.isEmpty()) {
            return;
        }
        executor.execute(() -> database.runInTransaction(() -> {
            for (int i = 0; i < trackIds.size(); i++) {
                playlistDao.updatePosition(playlistId, trackIds.get(i), i);
            }
            playlistDao.touch(playlistId, System.currentTimeMillis());
        }));
    }
}
