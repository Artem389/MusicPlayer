package com.artem389.musicplayer.ui;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.artem389.musicplayer.MusicPlayerApp;
import com.artem389.musicplayer.data.PlaylistRepository;
import com.artem389.musicplayer.data.PlaylistWithCount;
import com.artem389.musicplayer.data.Track;
import com.artem389.musicplayer.data.TrackRepository;

import java.util.Collections;
import java.util.List;

public class PlaylistsViewModel extends AndroidViewModel {
    private final PlaylistRepository playlistRepository;
    private final TrackRepository trackRepository;
    private final MutableLiveData<Long> selectedPlaylistId = new MutableLiveData<>();
    private final LiveData<List<Track>> selectedTracks;

    public PlaylistsViewModel(@NonNull Application application) {
        super(application);
        MusicPlayerApp app = (MusicPlayerApp) application;
        playlistRepository = app.getPlaylistRepository();
        trackRepository = app.getTrackRepository();
        selectedTracks = Transformations.switchMap(selectedPlaylistId, playlistId -> {
            if (playlistId == null) {
                MutableLiveData<List<Track>> empty = new MutableLiveData<>();
                empty.setValue(Collections.emptyList());
                return empty;
            }
            return playlistRepository.observeTracks(playlistId);
        });
    }

    public LiveData<List<PlaylistWithCount>> getPlaylists() {
        return playlistRepository.observePlaylists();
    }

    public LiveData<List<Track>> getSelectedTracks() {
        return selectedTracks;
    }

    public Long getSelectedPlaylistId() {
        return selectedPlaylistId.getValue();
    }

    public void selectPlaylist(long playlistId) {
        selectedPlaylistId.setValue(playlistId);
    }

    public void clearSelection() {
        selectedPlaylistId.setValue(null);
    }

    public void createPlaylist(String name) {
        playlistRepository.createPlaylist(name);
    }

    public void deletePlaylist(long playlistId) {
        playlistRepository.deletePlaylist(playlistId);
    }

    public void renamePlaylist(long playlistId, String name) {
        playlistRepository.renamePlaylist(playlistId, name);
    }

    public void reorderPlaylist(long playlistId, List<Long> trackIds) {
        playlistRepository.reorderTracks(playlistId, trackIds);
    }

    public void removeTrack(long playlistId, long trackId) {
        playlistRepository.removeTrack(playlistId, trackId);
    }

    public void toggleFavorite(Track track) {
        trackRepository.setFavorite(track.id, !track.favorite);
    }
}
