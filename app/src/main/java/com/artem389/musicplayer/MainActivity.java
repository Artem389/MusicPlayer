package com.artem389.musicplayer;

import android.Manifest;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.RecyclerView;

import com.artem389.musicplayer.data.SettingsRepository;
import com.artem389.musicplayer.data.Track;
import com.artem389.musicplayer.data.TrackRepository;
import com.artem389.musicplayer.data.UpdateManager;
import com.artem389.musicplayer.data.WaveStore;
import com.artem389.musicplayer.databinding.ActivityMainBinding;
import com.artem389.musicplayer.playback.PlaybackHelper;
import com.artem389.musicplayer.playback.PlaybackService;
import com.artem389.musicplayer.ui.LibraryFragment;
import com.artem389.musicplayer.ui.PlaylistsFragment;
import com.artem389.musicplayer.ui.SettingsFragment;
import com.artem389.musicplayer.ui.UpdateFlow;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "MainActivity";
    public static final String EXTRA_SHOW_TRACK_ID = "show_track_id";

    private ActivityMainBinding binding;
    private MediaController controller;
    private ListenableFuture<MediaController> controllerFuture;
    private List<Track> pendingTracks;
    private int pendingPosition = RecyclerView.NO_POSITION;
    private boolean pendingWave;
    private int playRequestToken;
    private Runnable pendingAfterNotification;
    private String currentFragmentTag;
    private TrackRepository trackRepository;
    private WaveStore waveStore;
    private long pendingShowTrackId = -1L;

    private final Handler progressHandler = new Handler(Looper.getMainLooper());
    private final Runnable progressRunnable = new Runnable() {
        @Override
        public void run() {
            updateMiniProgress();
            progressHandler.postDelayed(this, 500L);
        }
    };

    private final ActivityResultLauncher<String> notificationPermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestPermission(),
                    granted -> {
                        Runnable pending = pendingAfterNotification;
                        pendingAfterNotification = null;
                        if (pending != null) {
                            pending.run();
                        }
                    }
            );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        trackRepository = ((MusicPlayerApp) getApplication()).getTrackRepository();
        waveStore = ((MusicPlayerApp) getApplication()).getWaveStore();

        binding.bottomNav.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == R.id.nav_library) {
                showFragment(new LibraryFragment(), "library");
            } else if (id == R.id.nav_playlists) {
                showFragment(new PlaylistsFragment(), "playlists");
            } else if (id == R.id.nav_settings) {
                showFragment(new SettingsFragment(), "settings");
            }
            return true;
        });

        binding.miniPlayer.setOnClickListener(view ->
                startActivity(new Intent(this, FullPlayerActivity.class))
        );
        binding.miniPlay.setOnClickListener(view -> togglePlayback());

        if (savedInstanceState == null) {
            showFragment(new LibraryFragment(), "library");
            binding.bottomNav.setSelectedItemId(R.id.nav_library);
        }

        connectController();
        checkForUpdatesOnStart();
        handleShowTrackIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleShowTrackIntent(intent);
    }

    private void handleShowTrackIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        long trackId = intent.getLongExtra(EXTRA_SHOW_TRACK_ID, -1L);
        if (trackId > 0) {
            intent.removeExtra(EXTRA_SHOW_TRACK_ID);
            showTrackInLibrary(trackId);
        }
    }

    private void showTrackInLibrary(long trackId) {
        pendingShowTrackId = trackId;
        binding.bottomNav.setSelectedItemId(R.id.nav_library);
        Fragment current = getSupportFragmentManager().findFragmentByTag("library");
        if (current instanceof LibraryFragment && current.getView() != null) {
            pendingShowTrackId = -1L;
            ((LibraryFragment) current).showTrack(trackId);
        } else if (!"library".equals(currentFragmentTag)) {
            showFragment(new LibraryFragment(), "library");
        }
    }

    public long consumePendingShowTrackId() {
        long trackId = pendingShowTrackId;
        pendingShowTrackId = -1L;
        return trackId;
    }

    private void checkForUpdatesOnStart() {
        SettingsRepository settings = ((MusicPlayerApp) getApplication())
                .getSettingsRepository();
        new UpdateManager(this).checkForUpdate((update, error) -> {
            if (update == null || isFinishing() || isDestroyed()) {
                return;
            }
            if (update.version.equals(settings.getLastNotifiedUpdate())) {
                return;
            }
            settings.setLastNotifiedUpdate(update.version);
            UpdateFlow.show(this, update);
        });
    }

    private void connectController() {
        if (controller != null && controller.isConnected()) {
            return;
        }
        if (controllerFuture != null && !controllerFuture.isDone()) {
            return;
        }
        if (controller != null) {
            controller.removeListener(playerListener);
            controller.release();
            controller = null;
        }
        SessionToken sessionToken = new SessionToken(
                this,
                new ComponentName(this, PlaybackService.class)
        );
        controllerFuture = new MediaController.Builder(this, sessionToken).buildAsync();
        controllerFuture.addListener(() -> {
            if (isDestroyed()) {
                return;
            }
            try {
                controller = controllerFuture.get();
                controller.addListener(playerListener);
                updateMiniPlayer();
                if (pendingTracks != null) {
                    playPending();
                }
            } catch (Exception exception) {
                Log.e(TAG, "MediaController connection failed", exception);
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private final Player.Listener playerListener = new Player.Listener() {
        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            updateMiniPlayer();
        }

        @Override
        public void onMediaItemTransition(@Nullable MediaItem mediaItem, int reason) {
            updateMiniPlayer();
        }

        @Override
        public void onPlaybackStateChanged(int playbackState) {
            updateMiniPlayer();
        }
    };

    private void showFragment(Fragment fragment, String tag) {
        if (tag.equals(currentFragmentTag)) {
            return;
        }
        currentFragmentTag = tag;
        getSupportFragmentManager()
                .beginTransaction()
                .replace(R.id.fragmentContainer, fragment, tag)
                .commit();
    }

    public void playTracks(List<Track> tracks, int position) {
        if (tracks == null || tracks.isEmpty() || position < 0 || position >= tracks.size()) {
            return;
        }
        final int token = ++playRequestToken;
        List<Track> copy = new ArrayList<>(tracks);
        ensureNotificationPermission(() -> {
            if (token != playRequestToken) {
                return;
            }
            pendingTracks = copy;
            pendingPosition = position;
            pendingWave = false;
            if (controller != null) {
                playPending();
            }
        });
    }

    public void startWave() {
        if (trackRepository == null) {
            return;
        }
        final int token = ++playRequestToken;
        ensureNotificationPermission(() -> {
            if (token != playRequestToken) {
                return;
            }
            final long currentId = controller == null
                    ? -1L
                    : PlaybackHelper.trackId(controller.getCurrentMediaItem());
            trackRepository.loadWaveCandidates(candidates -> {
                Track current = null;
                if (currentId > 0 && candidates != null) {
                    for (Track candidate : candidates) {
                        if (candidate.id == currentId) {
                            current = candidate;
                            break;
                        }
                    }
                }
                final List<Track> wave = waveStore.nextBatch(
                        candidates,
                        current,
                        Collections.<Long>emptySet(),
                        WaveStore.BATCH_SIZE,
                        new Random()
                );
                runOnUiThread(() -> {
                    if (token != playRequestToken || isFinishing() || isDestroyed()) {
                        return;
                    }
                    if (wave.isEmpty()) {
                        Toast.makeText(this, R.string.wave_empty, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    List<Long> queueIds = new ArrayList<>(wave.size());
                    for (Track track : wave) {
                        queueIds.add(track.id);
                    }
                    waveStore.saveQueue(queueIds, wave.get(0).id, true);
                    pendingTracks = wave;
                    pendingPosition = 0;
                    pendingWave = true;
                    Toast.makeText(this, R.string.wave_started, Toast.LENGTH_SHORT).show();
                    if (controller != null) {
                        playPending();
                    }
                });
            });
        });
    }

    public void removeTrackFromWave(long trackId) {
        if (controller == null || waveStore == null) {
            return;
        }
        if (!PlaybackHelper.isWaveItem(controller.getCurrentMediaItem())) {
            return;
        }
        int currentIndex = controller.getCurrentMediaItemIndex();
        int count = controller.getMediaItemCount();
        for (int i = count - 1; i > currentIndex; i--) {
            if (PlaybackHelper.trackId(controller.getMediaItemAt(i)) == trackId) {
                controller.removeMediaItems(i, i + 1);
            }
        }
        saveWaveQueue();
    }

    private void saveWaveQueue() {
        if (controller == null || waveStore == null) {
            return;
        }
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < controller.getMediaItemCount(); i++) {
            long id = PlaybackHelper.trackId(controller.getMediaItemAt(i));
            if (id > 0) {
                ids.add(id);
            }
        }
        long currentId = PlaybackHelper.trackId(controller.getCurrentMediaItem());
        if (currentId > 0) {
            waveStore.saveQueue(ids, currentId, true);
        }
    }

    private void ensureNotificationPermission(Runnable after) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            pendingAfterNotification = after;
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
        } else {
            after.run();
        }
    }

    private void playPending() {
        if (controller == null || pendingTracks == null || pendingTracks.isEmpty()) {
            return;
        }
        int position = pendingPosition;
        if (position < 0 || position >= pendingTracks.size()) {
            position = 0;
        }
        controller.setMediaItems(
                PlaybackHelper.toMediaItems(pendingTracks, pendingWave),
                position,
                0L
        );
        controller.prepare();
        controller.play();
        pendingTracks = null;
        pendingPosition = RecyclerView.NO_POSITION;
        pendingWave = false;
        updateMiniPlayer();
    }

    private void togglePlayback() {
        if (controller == null) {
            return;
        }
        if (controller.isPlaying()) {
            controller.pause();
        } else {
            if (controller.getPlaybackState() == Player.STATE_IDLE) {
                controller.prepare();
            }
            controller.play();
        }
    }

    private void updateMiniPlayer() {
        if (binding == null) {
            return;
        }
        if (controller == null || controller.getCurrentMediaItem() == null) {
            binding.miniPlayer.setVisibility(android.view.View.GONE);
            return;
        }

        MediaItem item = controller.getCurrentMediaItem();
        if (item == null) {
            binding.miniPlayer.setVisibility(android.view.View.GONE);
            return;
        }

        binding.miniPlayer.setVisibility(android.view.View.VISIBLE);
        binding.miniWaveBadge.setVisibility(
                PlaybackHelper.isWaveItem(item) ? android.view.View.VISIBLE : android.view.View.GONE
        );
        MediaMetadata metadata = item.mediaMetadata;
        CharSequence title = metadata.title;
        CharSequence artist = metadata.artist;
        binding.miniTitle.setText(title == null ? getString(R.string.playing) : title);
        binding.miniArtist.setText(artist == null ? "" : artist);
        long duration = controller.getDuration();
        if (duration <= 0) {
            duration = PlaybackHelper.durationMs(item);
        }
        binding.miniDuration.setText(PlaybackHelper.formatDuration(duration));
        binding.miniDuration.setVisibility(
                duration > 0 ? android.view.View.VISIBLE : android.view.View.GONE
        );
        binding.miniPlay.setImageResource(
                controller.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play
        );
        binding.miniPlay.setContentDescription(
                getString(controller.isPlaying() ? R.string.pause : R.string.play)
        );

        if (item.localConfiguration != null && item.localConfiguration.uri != null) {
            com.artem389.musicplayer.data.CoverLoader
                    .get(this)
                    .load(item.localConfiguration.uri.toString(), binding.miniCover);
        }
        updateMiniProgress();
    }

    private void updateMiniProgress() {
        if (binding == null || controller == null) {
            return;
        }
        long duration = controller.getDuration();
        long position = controller.getCurrentPosition();
        binding.miniProgress.setMax(1000);
        if (duration > 0) {
            int progress = (int) Math.max(0, Math.min(1000, position * 1000 / duration));
            binding.miniProgress.setProgress(progress);
        } else {
            binding.miniProgress.setProgress(0);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        AppVisibility.onActivityStarted();
        if (controller == null || !controller.isConnected()) {
            connectController();
        }
        progressHandler.removeCallbacks(progressRunnable);
        progressHandler.post(progressRunnable);
        updateMiniPlayer();
    }

    @Override
    protected void onStop() {
        AppVisibility.onActivityStopped();
        progressHandler.removeCallbacks(progressRunnable);
        releaseController();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        progressHandler.removeCallbacksAndMessages(null);
        releaseController();
        super.onDestroy();
    }

    private void releaseController() {
        if (controller != null) {
            controller.removeListener(playerListener);
            controller.release();
            controller = null;
        } else if (controllerFuture != null) {
            MediaController.releaseFuture(controllerFuture);
        }
        controllerFuture = null;
    }
}
