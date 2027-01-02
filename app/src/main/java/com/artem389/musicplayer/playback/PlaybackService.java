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
import com.artem389.musicplayer.data.WaveStore;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public class PlaybackService extends MediaSessionService {
    private static final String TAG = "PlaybackService";
    private static final int WAVE_PREFETCH = 3;
    private static final long HEARD_MS = 45_000L;
    private static final long SKIP_BELOW_MS = 15_000L;
    private static final long RESTORE_PROTECT_MS = 2_000L;

    private ExoPlayer player;
    private MediaSession mediaSession;
    private SettingsRepository settingsRepository;
    private TrackRepository trackRepository;
    private WaveStore waveStore;
    private boolean waveLoadInFlight;
    private Runnable heardRunnable;
    private boolean heardRecorded;
    private long heardTrackId = -1L;
    private int heardItemIndex = -1;
    private boolean restoringWave;
    private long restoringTrackId = -1L;
    private final Handler autoHideHandler = new Handler(Looper.getMainLooper());

    private final Runnable clearRestoreRunnable = new Runnable() {
        @Override
        public void run() {
            restoringWave = false;
            restoringTrackId = -1L;
        }
    };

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
            if (waveStore != null) {
                waveStore.setActive(false);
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
                scheduleHeardCheck();
            } else {
                maybeMarkHeardNow();
                cancelHeardCheck();
                scheduleAutoHide();
            }
        }

        @Override
        public void onMediaItemTransition(@Nullable MediaItem mediaItem, int reason) {
            if (mediaItem == null || trackRepository == null) {
                cancelHeardCheck();
                return;
            }
            long trackId = PlaybackHelper.trackId(mediaItem);
            if (restoringWave) {
                autoHideHandler.removeCallbacks(clearRestoreRunnable);
                if (trackId == restoringTrackId) {
                    restoringWave = false;
                    restoringTrackId = -1L;
                    resetHeard();
                    if (waveStore != null && trackId > 0) {
                        waveStore.saveCurrent(trackId, true);
                    }
                    return;
                }
                restoringWave = false;
                restoringTrackId = -1L;
            }
            if (trackId > 0) {
                trackRepository.recordPlay(trackId);
            }
            if (waveStore != null) {
                if (PlaybackHelper.isWaveItem(mediaItem)) {
                    if (trackId > 0) {
                        waveStore.saveCurrent(trackId, true);
                    }
                } else {
                    waveStore.setActive(false);
                }
            }
            resetHeard();
            scheduleHeardCheck();
            maybeExtendWave();
        }

        @Override
        public void onPositionDiscontinuity(
                Player.PositionInfo oldPosition,
                Player.PositionInfo newPosition,
                int reason
        ) {
            if (trackRepository != null
                    && oldPosition.mediaItem != null
                    && oldPosition.mediaItemIndex != newPosition.mediaItemIndex
                    && (reason == Player.DISCONTINUITY_REASON_SEEK
                            || reason == Player.DISCONTINUITY_REASON_SKIP)) {
                long trackId = PlaybackHelper.trackId(oldPosition.mediaItem);
                if (trackId > 0 && isSkip(oldPosition.positionMs, oldPosition.mediaItem)) {
                    trackRepository.recordSkip(trackId);
                }
            }
            scheduleHeardCheck();
        }

        @Override
        public void onPlaybackStateChanged(int playbackState) {
            if (playbackState == Player.STATE_READY) {
                scheduleHeardCheck();
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        settingsRepository = new SettingsRepository(this);
        trackRepository = ((MusicPlayerApp) getApplication()).getTrackRepository();
        waveStore = ((MusicPlayerApp) getApplication()).getWaveStore();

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
        restoreWave();
    }

    @Nullable
    @Override
    public MediaSession onGetSession(MediaSession.ControllerInfo controllerInfo) {
        return mediaSession;
    }

    private boolean isSkip(long positionMs, MediaItem item) {
        long duration = PlaybackHelper.durationMs(item);
        if (duration > 0 && positionMs * 100L >= duration * 60L) {
            return false;
        }
        return positionMs < SKIP_BELOW_MS;
    }

    private void maybeExtendWave() {
        if (player == null || trackRepository == null || waveStore == null || waveLoadInFlight) {
            return;
        }
        MediaItem currentItem = player.getCurrentMediaItem();
        if (!PlaybackHelper.isWaveItem(currentItem)) {
            return;
        }
        int count = player.getMediaItemCount();
        int index = player.getCurrentMediaItemIndex();
        if (count <= 0 || index < 0 || count - index - 1 > WAVE_PREFETCH) {
            return;
        }
        waveLoadInFlight = true;
        final int expectedCount = count;
        final long currentTrackId = PlaybackHelper.trackId(currentItem);
        final Set<Long> upcoming = new LinkedHashSet<>();
        for (int i = index + 1; i < count; i++) {
            long id = PlaybackHelper.trackId(player.getMediaItemAt(i));
            if (id > 0) {
                upcoming.add(id);
            }
        }
        trackRepository.loadWaveCandidates(candidates -> {
            Track current = null;
            if (currentTrackId > 0 && candidates != null) {
                for (Track candidate : candidates) {
                    if (candidate.id == currentTrackId) {
                        current = candidate;
                        break;
                    }
                }
            }
            List<Track> next = waveStore.nextBatch(
                    candidates,
                    current,
                    upcoming,
                    WaveStore.BATCH_SIZE,
                    new Random()
            );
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
                saveWaveQueue();
                Log.d(TAG, "Wave extended: +" + waveTracks.size());
            });
        });
    }

    private void restoreWave() {
        if (waveStore == null || trackRepository == null || !waveStore.isActive()) {
            return;
        }
        final List<Long> queueIds = waveStore.getQueueIds();
        if (queueIds.isEmpty()) {
            return;
        }
        final long savedCurrent = waveStore.getCurrentId();
        trackRepository.loadTracksByIds(queueIds, tracks -> {
            if (player == null || player.getMediaItemCount() > 0 || tracks.isEmpty()) {
                return;
            }
            List<MediaItem> items = PlaybackHelper.toMediaItems(tracks, true);
            int index = 0;
            if (savedCurrent > 0) {
                for (int i = 0; i < items.size(); i++) {
                    if (PlaybackHelper.trackId(items.get(i)) == savedCurrent) {
                        index = i;
                        break;
                    }
                }
            }
            restoringWave = true;
            restoringTrackId = PlaybackHelper.trackId(items.get(index));
            player.setMediaItems(items, index, 0L);
            autoHideHandler.removeCallbacks(clearRestoreRunnable);
            autoHideHandler.postDelayed(clearRestoreRunnable, RESTORE_PROTECT_MS);
        });
    }

    private void saveWaveQueue() {
        if (player == null || waveStore == null) {
            return;
        }
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < player.getMediaItemCount(); i++) {
            long id = PlaybackHelper.trackId(player.getMediaItemAt(i));
            if (id > 0) {
                ids.add(id);
            }
        }
        long currentId = PlaybackHelper.trackId(player.getCurrentMediaItem());
        if (currentId > 0) {
            waveStore.saveQueue(ids, currentId, true);
        }
    }

    private void scheduleHeardCheck() {
        cancelHeardCheck();
        if (player == null || trackRepository == null) {
            return;
        }
        MediaItem item = player.getCurrentMediaItem();
        if (item == null) {
            return;
        }
        final long trackId = PlaybackHelper.trackId(item);
        if (trackId <= 0) {
            return;
        }
        final int index = player.getCurrentMediaItemIndex();
        if (heardRecorded && heardTrackId == trackId && heardItemIndex == index) {
            return;
        }
        long duration = player.getDuration();
        if (duration <= 0) {
            duration = PlaybackHelper.durationMs(item);
        }
        long threshold = heardThreshold(duration);
        long position = player.getCurrentPosition();
        if (position >= threshold) {
            markHeard(trackId, index);
            return;
        }
        if (!player.isPlaying()) {
            return;
        }
        final long delay = Math.max(1L, threshold - position);
        heardRunnable = new Runnable() {
            @Override
            public void run() {
                if (player == null) {
                    return;
                }
                MediaItem current = player.getCurrentMediaItem();
                if (current == null
                        || player.getCurrentMediaItemIndex() != index
                        || PlaybackHelper.trackId(current) != trackId) {
                    return;
                }
                if (!player.isPlaying()) {
                    return;
                }
                long durationNow = player.getDuration();
                if (durationNow <= 0) {
                    durationNow = PlaybackHelper.durationMs(current);
                }
                if (player.getCurrentPosition() >= heardThreshold(durationNow)) {
                    markHeard(trackId, index);
                } else {
                    scheduleHeardCheck();
                }
            }
        };
        autoHideHandler.postDelayed(heardRunnable, delay);
    }

    private void maybeMarkHeardNow() {
        if (player == null) {
            return;
        }
        MediaItem item = player.getCurrentMediaItem();
        if (item == null) {
            return;
        }
        long trackId = PlaybackHelper.trackId(item);
        if (trackId <= 0) {
            return;
        }
        int index = player.getCurrentMediaItemIndex();
        if (heardRecorded && heardTrackId == trackId && heardItemIndex == index) {
            return;
        }
        long duration = player.getDuration();
        if (duration <= 0) {
            duration = PlaybackHelper.durationMs(item);
        }
        if (player.getCurrentPosition() >= heardThreshold(duration)) {
            markHeard(trackId, index);
        }
    }

    private void markHeard(long trackId, int index) {
        if (heardRecorded && heardTrackId == trackId && heardItemIndex == index) {
            return;
        }
        heardRecorded = true;
        heardTrackId = trackId;
        heardItemIndex = index;
        trackRepository.recordHeard(trackId);
    }

    private static long heardThreshold(long durationMs) {
        if (durationMs <= 0) {
            return HEARD_MS;
        }
        long percent = Math.max(1L, durationMs * 60L / 100L);
        return Math.min(HEARD_MS, percent);
    }

    private void resetHeard() {
        cancelHeardCheck();
        heardRecorded = false;
        heardTrackId = -1L;
        heardItemIndex = -1;
    }

    private void cancelHeardCheck() {
        if (heardRunnable != null) {
            autoHideHandler.removeCallbacks(heardRunnable);
            heardRunnable = null;
        }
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
