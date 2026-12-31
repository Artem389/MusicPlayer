package com.artem389.musicplayer.playback;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

import com.artem389.musicplayer.AppVisibility;
import com.artem389.musicplayer.MainActivity;
import com.artem389.musicplayer.MusicPlayerApp;
import com.artem389.musicplayer.data.SettingsRepository;
import com.artem389.musicplayer.data.Track;
import com.artem389.musicplayer.data.TrackRepository;
import com.artem389.musicplayer.data.WaveGenerator;

import java.util.List;
import java.util.Random;

public class PlaybackService extends MediaSessionService {
    private static final String TAG = "PlaybackService";
    private static final int WAVE_PREFETCH = 3;

    private ExoPlayer player;
    private MediaSession mediaSession;
    private SettingsRepository settingsRepository;
    private TrackRepository trackRepository;
    private boolean waveLoadInFlight;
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

        @Override
        public void onMediaItemTransition(@Nullable MediaItem mediaItem, int reason) {
            if (mediaItem == null || trackRepository == null) {
                return;
            }
            long trackId = PlaybackHelper.trackId(mediaItem);
            if (trackId > 0) {
                trackRepository.recordPlay(trackId);
            }
            maybeExtendWave();
        }

        @Override
        public void onPositionDiscontinuity(
                Player.PositionInfo oldPosition,
                Player.PositionInfo newPosition,
                int reason
        ) {
            if (trackRepository == null
                    || oldPosition.mediaItemIndex == newPosition.mediaItemIndex
                    || oldPosition.mediaItem == null) {
                return;
            }
            if (reason != Player.DISCONTINUITY_REASON_SEEK
                    && reason != Player.DISCONTINUITY_REASON_SKIP) {
                return;
            }
            long trackId = PlaybackHelper.trackId(oldPosition.mediaItem);
            if (trackId > 0 && isSkip(oldPosition.positionMs, oldPosition.mediaItem)) {
                trackRepository.recordSkip(trackId);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        settingsRepository = new SettingsRepository(this);
        trackRepository = ((MusicPlayerApp) getApplication()).getTrackRepository();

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

    private boolean isSkip(long positionMs, MediaItem item) {
        long duration = PlaybackHelper.durationMs(item);
        long threshold = duration > 0
                ? Math.min(30_000L, Math.max(1L, duration / 2L))
                : 30_000L;
        return positionMs < threshold;
    }

    private void maybeExtendWave() {
        if (player == null || trackRepository == null || waveLoadInFlight) {
            return;
        }
        if (!PlaybackHelper.isWaveItem(player.getCurrentMediaItem())) {
            return;
        }
        int count = player.getMediaItemCount();
        int index = player.getCurrentMediaItemIndex();
        if (count <= 0 || index < 0 || count - index - 1 > WAVE_PREFETCH) {
            return;
        }
        waveLoadInFlight = true;
        final int expectedCount = count;
        final long lastTrackId = PlaybackHelper.trackId(player.getMediaItemAt(count - 1));
        trackRepository.loadWaveCandidates(candidates -> {
            List<Track> next = null;
            if (candidates != null && !candidates.isEmpty()) {
                Track previous = null;
                if (lastTrackId > 0) {
                    for (Track candidate : candidates) {
                        if (candidate.id == lastTrackId) {
                            previous = candidate;
                            break;
                        }
                    }
                }
                next = WaveGenerator.generate(candidates, previous, new Random());
            }
            final List<Track> waveTracks = next;
            autoHideHandler.post(() -> {
                waveLoadInFlight = false;
                if (player == null || waveTracks == null || waveTracks.isEmpty()) {
                    return;
                }
                if (player.getMediaItemCount() != expectedCount
                        || !PlaybackHelper.isWaveItem(player.getCurrentMediaItem())) {
                    return;
                }
                player.addMediaItems(PlaybackHelper.toMediaItems(waveTracks, true));
                Log.d(TAG, "Wave extended: +" + waveTracks.size());
            });
        });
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
