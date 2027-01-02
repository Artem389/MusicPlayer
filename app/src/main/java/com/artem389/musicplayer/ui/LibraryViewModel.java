package com.artem389.musicplayer.ui;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.artem389.musicplayer.MusicPlayerApp;
import com.artem389.musicplayer.data.LibraryQuery;
import com.artem389.musicplayer.data.Playlist;
import com.artem389.musicplayer.data.PlaylistRepository;
import com.artem389.musicplayer.data.Track;
import com.artem389.musicplayer.data.TrackRepository;

import java.util.List;

public class LibraryViewModel extends AndroidViewModel {
    private final TrackRepository repository;
    private final PlaylistRepository playlistRepository;
    private final MutableLiveData<LibraryQuery> libraryQuery =
            new MutableLiveData<>(new LibraryQuery());
    private final LiveData<List<Track>> tracks;

    public LibraryViewModel(@NonNull Application application) {
        super(application);
        repository = ((MusicPlayerApp) application).getTrackRepository();
        playlistRepository = ((MusicPlayerApp) application).getPlaylistRepository();
        tracks = Transformations.switchMap(libraryQuery, repository::observeFiltered);
    }

    public LiveData<List<Track>> getTracks() {
        return tracks;
    }

    public LiveData<List<Playlist>> getPlaylists() {
        return playlistRepository.observePlaylistList();
    }

    public LiveData<List<String>> getAuthors() {
        return repository.observeAuthors();
    }

    public LiveData<Integer> getCountMusic() {
        return repository.observeCount(Track.CATEGORY_MUSIC);
    }

    public LiveData<Integer> getCountHidden() {
        return repository.observeCount(Track.CATEGORY_HIDDEN);
    }

    public LiveData<Integer> getCountOther() {
        return repository.observeCount(Track.CATEGORY_OTHER);
    }

    public LiveData<Integer> getTotalCount() {
        return repository.observeTotal();
    }

    public LiveData<Boolean> getScanning() {
        return repository.observeScanning();
    }

    public LibraryQuery getCurrentQuery() {
        LibraryQuery value = libraryQuery.getValue();
        return value == null ? new LibraryQuery() : value.copy();
    }

    public void setCategory(int category) {
        LibraryQuery query = getCurrentQuery();
        if (query.category != category) {
            query.category = category;
            publish(query);
        }
    }

    public void setSearch(String search) {
        LibraryQuery query = getCurrentQuery();
        String normalized = search == null ? "" : search.trim();
        if (!normalized.equals(query.search)) {
            query.search = normalized;
            publish(query);
        }
    }

    public void setFavoritesOnly(boolean favoritesOnly) {
        LibraryQuery query = getCurrentQuery();
        query.favoritesOnly = favoritesOnly;
        publish(query);
    }

    public void setAuthor(String author) {
        LibraryQuery query = getCurrentQuery();
        query.author = author == null ? "" : author;
        publish(query);
    }

    public void setSortMode(int sortMode) {
        LibraryQuery query = getCurrentQuery();
        query.sortMode = sortMode;
        publish(query);
    }

    public void setDateField(int dateField) {
        LibraryQuery query = getCurrentQuery();
        query.dateField = dateField;
        publish(query);
    }

    public void setDateRange(long dateFrom, long dateTo) {
        LibraryQuery query = getCurrentQuery();
        query.dateFrom = dateFrom;
        query.dateTo = dateTo;
        publish(query);
    }

    public void resetFilters() {
        LibraryQuery query = new LibraryQuery();
        query.category = getCurrentQuery().category;
        publish(query);
    }

    private void publish(LibraryQuery query) {
        libraryQuery.setValue(query);
    }

    public void scan() {
        repository.scan();
    }

    public void rescan() {
        repository.rescan();
    }

    public void loadTrack(long trackId, TrackRepository.TrackCallback callback) {
        repository.loadTrack(trackId, callback);
    }

    public void focusTrack(Track track) {
        if (track == null) {
            return;
        }
        LibraryQuery query = new LibraryQuery();
        query.category = track.category;
        publish(query);
    }

    public void toggleFavorite(Track track) {
        repository.setFavorite(track.id, !track.favorite);
    }

    public void moveToCategory(Track track, int category) {
        repository.setCategory(track.id, category);
    }

    public void setWaveExcluded(long trackId, boolean excluded) {
        repository.setWaveExcluded(trackId, excluded);
    }

    public void addToPlaylist(long playlistId, long trackId) {
        playlistRepository.addTrack(playlistId, trackId);
    }

    public void deleteTrack(long trackId) {
        repository.deleteTrack(trackId);
    }
}
