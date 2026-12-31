package com.artem389.musicplayer.playback;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

import com.artem389.musicplayer.AppVisibility;
import com.artem389.musicplayer.MainActivity;
import com.artem389.musicplayer.data.SettingsRepository;

public class PlaybackService extends MediaSessionService {
    private ExoPlayer player;
    private MediaSession mediaSession;
    private SettingsRepository settingsRepository;
    private final Handler autoHideHandler = new Handler(Looper.getMainLooper());

    private final Runnable autoHideRunnable = new Runnable() {
        @Override
        public void run() {
            if (settingsRepository == null
                    || settingsRepository.getNotificationTimeoutMinutes() <= 0) {
                return;
            }
            if (player == null || player.isPlaying()) {
                return;
            }
            if (player.getCurrentMediaItem() == null) {
                return;
            }
            if (AppVisibility.isVisible()) {
                scheduleAutoHide();
                return;
            }
            player.stop();
            player.clearMediaItems();
            stopSelf();
        }
    };

    private final Player.Listener playerListener = new Player.Listener() {
        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            if (isPlaying) {
                autoHideHandler.removeCallbacks(autoHideRunnable);
            } else {
                scheduleAutoHide();
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        settingsRepository = new SettingsRepository(this);

        player = new ExoPlayer.Builder(this).build();
        player.setAudioAttributes(
                new AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                true
        );
        player.setHandleAudioBecomingNoisy(true);
        player.addListener(playerListener);

        Intent sessionIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this,
                0,
                sessionIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        mediaSession = new MediaSession.Builder(this, player)
                .setSessionActivity(pendingIntent)
                .build();
    }

    @Nullable
    @Override
    public MediaSession onGetSession(MediaSession.ControllerInfo controllerInfo) {
        return mediaSession;
    }

    private void scheduleAutoHide() {
        if (settingsRepository == null) {
            return;
        }
        int minutes = settingsRepository.getNotificationTimeoutMinutes();
        if (minutes <= 0) {
            return;
        }
        autoHideHandler.removeCallbacks(autoHideRunnable);
        autoHideHandler.postDelayed(autoHideRunnable, minutes * 60_000L);
    }

    @Override
    public void onDestroy() {
        autoHideHandler.removeCallbacksAndMessages(null);
        if (mediaSession != null) {
            mediaSession.release();
            mediaSession = null;
        }
        if (player != null) {
            player.release();
            player = null;
        }
        super.onDestroy();
    }
}
