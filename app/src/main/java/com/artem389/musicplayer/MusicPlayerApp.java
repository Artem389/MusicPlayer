package com.artem389.musicplayer;

import android.app.Application;

import com.artem389.musicplayer.data.SettingsRepository;
import com.artem389.musicplayer.data.TrackRepository;

public class MusicPlayerApp extends Application {
    private TrackRepository trackRepository;
    private SettingsRepository settingsRepository;

    @Override
    public void onCreate() {
        super.onCreate();
        trackRepository = new TrackRepository(this);
        settingsRepository = new SettingsRepository(this);
    }

    public TrackRepository getTrackRepository() {
        return trackRepository;
    }

    public SettingsRepository getSettingsRepository() {
        return settingsRepository;
    }
}
