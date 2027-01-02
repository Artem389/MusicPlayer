package com.artem389.musicplayer;

import android.app.Application;

import com.artem389.musicplayer.data.BackupManager;
import com.artem389.musicplayer.data.LyricsRepository;
import com.artem389.musicplayer.data.PlaylistRepository;
import com.artem389.musicplayer.data.SettingsRepository;
import com.artem389.musicplayer.data.StatisticsRepository;
import com.artem389.musicplayer.data.TrackRepository;
import com.artem389.musicplayer.data.WaveStore;

public class MusicPlayerApp extends Application {
    private TrackRepository trackRepository;
    private PlaylistRepository playlistRepository;
    private SettingsRepository settingsRepository;
    private BackupManager backupManager;
    private LyricsRepository lyricsRepository;
    private StatisticsRepository statisticsRepository;
    private WaveStore waveStore;

    @Override
    public void onCreate() {
        super.onCreate();
        trackRepository = new TrackRepository(this);
        playlistRepository = new PlaylistRepository(this);
        settingsRepository = new SettingsRepository(this);
        backupManager = new BackupManager(this);
        lyricsRepository = new LyricsRepository(this);
        statisticsRepository = new StatisticsRepository(this);
        waveStore = new WaveStore(this);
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

    public BackupManager getBackupManager() {
        return backupManager;
    }

    public LyricsRepository getLyricsRepository() {
        return lyricsRepository;
    }

    public StatisticsRepository getStatisticsRepository() {
        return statisticsRepository;
    }

    public WaveStore getWaveStore() {
        return waveStore;
    }
}
