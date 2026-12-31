package com.artem389.musicplayer;

import android.app.Application;

import com.artem389.musicplayer.data.PlaylistRepository;
import com.artem389.musicplayer.data.SettingsRepository;
import com.artem389.musicplayer.data.TrackRepository;

public class MusicPlayerApp extends Application {
    private TrackRepository trackRepository;
    private PlaylistRepository playlistRepository;
    private SettingsRepository settingsRepository;

    @Override
    public void onCreate() {
        super.onCreate();
        trackRepository = new TrackRepository(this);
        playlistRepository = new PlaylistRepository(this);
        settingsRepository = new SettingsRepository(this);
    }

    public TrackRepository getTrackRepository() {
        return trackRepository;
    }

    public PlaylistRepository getPlaylistRepository() {
        return playlistRepository;
    }

    public SettingsRepository getSettingsRepository() {
        return settingsRepository;
    }
}
