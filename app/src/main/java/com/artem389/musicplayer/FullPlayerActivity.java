package com.artem389.musicplayer;

import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.Log;
import android.view.View;
import android.widget.SeekBar;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;

import com.artem389.musicplayer.data.CoverLoader;
import com.artem389.musicplayer.data.LrcParser;
import com.artem389.musicplayer.data.Lyrics;
import com.artem389.musicplayer.data.LyricsRepository;
import com.artem389.musicplayer.databinding.ActivityFullPlayerBinding;
import com.artem389.musicplayer.playback.PlaybackHelper;
import com.artem389.musicplayer.playback.PlaybackService;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.List;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;

public class FullPlayerActivity extends AppCompatActivity {
    private static final String TAG = "FullPlayerActivity";

    private ActivityFullPlayerBinding binding;
    private MediaController controller;
    private ListenableFuture<MediaController> controllerFuture;
    private boolean seeking;
    private LyricsRepository lyricsRepository;
    private LiveData<Lyrics> lyricsLiveData;
    private Observer<Lyrics> lyricsObserver;
    private long currentTrackId = -1L;
    private List<LrcParser.Line> timedLines = new ArrayList<>();
    private String plainLyricsText = "";
    private String lyricsSource = "";
    private int activeLyricLine = -1;
    private boolean lyricsExpanded;

    private final Handler progressHandler = new Handler(Looper.getMainLooper());
    private final Runnable progressRunnable = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            progressHandler.postDelayed(this, 500L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityFullPlayerBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.toolbar.setNavigationOnClickListener(v -> finish());
        binding.playPause.setOnClickListener(v -> togglePlayback());
        binding.lyricsHeader.setOnClickListener(v -> toggleLyrics());
        binding.openLyricsButton.setOnClickListener(v -> openLyrics());
        binding.showInListButton.setOnClickListener(v -> showInList());
        lyricsRepository = ((MusicPlayerApp) getApplication()).getLyricsRepository();
        binding.lyricsContent.setVisibility(View.GONE);
        binding.lyricsExpandIcon.setImageResource(R.drawable.ic_expand_more);
        binding.previous.setOnClickListener(v -> {
            if (controller != null) {
                controller.seekToPreviousMediaItem();
            }
        });
        binding.next.setOnClickListener(v -> {
            if (controller != null) {
                controller.seekToNextMediaItem();
            }
        });
        binding.seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    binding.currentTime.setText(formatTime(progress));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                seeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                seeking = false;
                if (controller != null) {
                    controller.seekTo(seekBar.getProgress());
                }
            }
        });

        connectController();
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
                updateUi();
            } catch (Exception exception) {
                Log.e(TAG, "MediaController connection failed", exception);
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private final Player.Listener playerListener = new Player.Listener() {
        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            updateUi();
        }

        @Override
        public void onMediaItemTransition(@Nullable MediaItem mediaItem, int reason) {
            updateUi();
        }

        @Override
        public void onPlaybackStateChanged(int playbackState) {
            updateUi();
        }
    };

    private void updateUi() {
        if (binding == null) {
            return;
        }
        if (controller == null) {
            return;
        }

        MediaItem item = controller.getCurrentMediaItem();
        if (item == null) {
            binding.title.setText(R.string.no_track);
            binding.artist.setText("");
            binding.duration.setText("");
            binding.waveBadge.setVisibility(View.GONE);
            binding.playPause.setImageResource(R.drawable.ic_play);
            clearLyrics();
            return;
        }

        loadLyricsForCurrent(item);
        binding.waveBadge.setVisibility(
                PlaybackHelper.isWaveItem(item) ? View.VISIBLE : View.GONE
        );
        MediaMetadata metadata = item.mediaMetadata;
        binding.title.setText(metadata.title == null ? getString(R.string.playing) : metadata.title);
        binding.artist.setText(metadata.artist == null ? "" : metadata.artist);
        long fileDuration = PlaybackHelper.durationMs(item);
        if (fileDuration <= 0) {
            fileDuration = controller.getDuration();
        }
        binding.duration.setText(PlaybackHelper.formatDuration(fileDuration));
        binding.playPause.setImageResource(
                controller.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play
        );
        binding.playPause.setContentDescription(
                getString(controller.isPlaying() ? R.string.pause : R.string.play)
        );

        if (item.localConfiguration != null && item.localConfiguration.uri != null) {
            CoverLoader.get(this).load(
                    item.localConfiguration.uri.toString(),
                    binding.cover
            );
        }

        long duration = controller.getDuration();
        if (duration > 0 && duration != C.TIME_UNSET) {
            binding.seekBar.setMax((int) Math.min(duration, Integer.MAX_VALUE));
            binding.totalTime.setText(formatTime(duration));
        } else {
            binding.seekBar.setMax(1);
            binding.totalTime.setText("--:--");
        }
        updateProgress();
    }

    private void updateProgress() {
        if (binding == null || controller == null) {
            return;
        }
        MediaItem item = controller.getCurrentMediaItem();
        if (item == null) {
            return;
        }
        long duration = controller.getDuration();
        long position = controller.getCurrentPosition();
        if (duration > 0 && duration != C.TIME_UNSET) {
            binding.seekBar.setMax((int) Math.min(duration, Integer.MAX_VALUE));
            if (!seeking) {
                binding.seekBar.setProgress((int) Math.max(0, Math.min(position, duration)));
            }
            binding.totalTime.setText(formatTime(duration));
        }
        binding.currentTime.setText(formatTime(position));
        updateLyricsDisplay(position);
    }

    private void loadLyricsForCurrent(MediaItem item) {
        long trackId;
        try {
            trackId = Long.parseLong(item.mediaId);
        } catch (NumberFormatException exception) {
            clearLyrics();
            return;
        }
        if (trackId == currentTrackId) {
            return;
        }
        currentTrackId = trackId;
        if (lyricsLiveData != null && lyricsObserver != null) {
            lyricsLiveData.removeObserver(lyricsObserver);
        }
        timedLines = new ArrayList<>();
        plainLyricsText = "";
        lyricsSource = "";
        activeLyricLine = -2;
        lyricsLiveData = lyricsRepository.observe(trackId);
        lyricsObserver = this::onLyricsChanged;
        lyricsLiveData.observe(this, lyricsObserver);
        lyricsRepository.loadEmbedded(trackId, (lyrics, error) -> {
            // LiveData обновится после сохранения встроенного текста.
        });
    }

    private void clearLyrics() {
        if (lyricsLiveData != null && lyricsObserver != null) {
            lyricsLiveData.removeObserver(lyricsObserver);
        }
        lyricsLiveData = null;
        lyricsObserver = null;
        currentTrackId = -1L;
        timedLines = new ArrayList<>();
        plainLyricsText = "";
        lyricsSource = "";
        activeLyricLine = -1;
        binding.lyricsInlineText.setText(R.string.lyrics_not_loaded);
        binding.lyricsSource.setText("");
    }

    private void onLyricsChanged(Lyrics lyrics) {
        timedLines = new ArrayList<>();
        plainLyricsText = "";
        lyricsSource = "";
        activeLyricLine = -2;
        if (lyrics != null) {
            lyricsSource = lyrics.source == null ? "" : lyrics.source;
            String synced = lyrics.syncedText == null ? "" : lyrics.syncedText;
            timedLines = LrcParser.parseTimed(synced);
            String plain = lyrics.plainText;
            if (plain == null || plain.trim().isEmpty()) {
                plain = LrcParser.toPlainText(synced);
            }
            plainLyricsText = plain == null ? "" : plain;
        }
        updateLyricsDisplay(controller == null ? 0L : controller.getCurrentPosition());
    }

    private void toggleLyrics() {
        lyricsExpanded = !lyricsExpanded;
        binding.lyricsContent.setVisibility(lyricsExpanded ? View.VISIBLE : View.GONE);
        binding.lyricsExpandIcon.setImageResource(
                lyricsExpanded ? R.drawable.ic_expand_less : R.drawable.ic_expand_more
        );
        if (lyricsExpanded) {
            activeLyricLine = -2;
            updateLyricsDisplay(controller == null ? 0L : controller.getCurrentPosition());
        }
    }

    private void updateLyricsDisplay(long position) {
        if (binding == null) {
            return;
        }
        if (timedLines == null || timedLines.isEmpty()) {
            binding.lyricsInlineText.setText(
                    plainLyricsText.isEmpty()
                            ? getString(R.string.lyrics_not_loaded)
                            : plainLyricsText
            );
            binding.lyricsSource.setText(sourceLabel(lyricsSource));
            return;
        }
        int newLine = -1;
        for (int i = 0; i < timedLines.size(); i++) {
            if (timedLines.get(i).timeMs <= position) {
                newLine = i;
            } else {
                break;
            }
        }
        if (newLine != activeLyricLine) {
            activeLyricLine = newLine;
            renderTimedLyrics(newLine);
        }
    }

    private void renderTimedLyrics(int activeLine) {
        StringBuilder builder = new StringBuilder();
        int[] starts = new int[timedLines.size()];
        for (int i = 0; i < timedLines.size(); i++) {
            starts[i] = builder.length();
            builder.append(timedLines.get(i).text).append('\n');
        }
        SpannableString text = new SpannableString(builder.toString());
        if (activeLine >= 0 && activeLine < timedLines.size()) {
            int activeStart = starts[activeLine];
            int activeEnd = activeStart + timedLines.get(activeLine).text.length();
            text.setSpan(
                    new BackgroundColorSpan(ContextCompat.getColor(this, R.color.accent_container)),
                    activeStart,
                    activeEnd,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            );
            text.setSpan(
                    new ForegroundColorSpan(ContextCompat.getColor(this, R.color.text_primary)),
                    activeStart,
                    activeEnd,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            );
            text.setSpan(
                    new StyleSpan(Typeface.BOLD),
                    activeStart,
                    activeEnd,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            );
        }
        binding.lyricsInlineText.setText(text);
        binding.lyricsSource.setText(sourceLabel(lyricsSource));

        if (activeLine < 0) {
            binding.lyricsScroll.smoothScrollTo(0, 0);
            return;
        }
        final int offset = starts[activeLine];
        binding.lyricsInlineText.post(() -> {
            Layout layout = binding.lyricsInlineText.getLayout();
            if (layout == null) {
                return;
            }
            int line = layout.getLineForOffset(offset);
            int y = layout.getLineTop(line);
            binding.lyricsScroll.smoothScrollTo(0, Math.max(0, y - 8));
        });
    }

    private String sourceLabel(String source) {
        if ("lrclib".equals(source)) {
            return getString(R.string.lyrics_source_lrclib);
        }
        if ("lrc".equals(source)) {
            return getString(R.string.lyrics_source_lrc);
        }
        if ("tag".equals(source)) {
            return getString(R.string.lyrics_source_tag);
        }
        return "";
    }

    private void openLyrics() {
        if (controller == null) {
            Toast.makeText(this, R.string.lyrics_need_track, Toast.LENGTH_SHORT).show();
            return;
        }
        MediaItem item = controller.getCurrentMediaItem();
        if (item == null) {
            Toast.makeText(this, R.string.lyrics_need_track, Toast.LENGTH_SHORT).show();
            return;
        }
        long trackId;
        try {
            trackId = Long.parseLong(item.mediaId);
        } catch (NumberFormatException exception) {
            Toast.makeText(this, R.string.lyrics_need_track, Toast.LENGTH_SHORT).show();
            return;
        }
        MediaMetadata metadata = item.mediaMetadata;
        Intent intent = new Intent(this, LyricsActivity.class);
        intent.putExtra(LyricsActivity.EXTRA_TRACK_ID, trackId);
        intent.putExtra(
                LyricsActivity.EXTRA_TITLE,
                metadata.title == null ? "" : metadata.title.toString()
        );
        intent.putExtra(
                LyricsActivity.EXTRA_ARTIST,
                metadata.artist == null ? "" : metadata.artist.toString()
        );
        intent.putExtra(LyricsActivity.EXTRA_DURATION, PlaybackHelper.durationMs(item));
        startActivity(intent);
    }

    private void showInList() {
        if (controller == null) {
            Toast.makeText(this, R.string.lyrics_need_track, Toast.LENGTH_SHORT).show();
            return;
        }
        MediaItem item = controller.getCurrentMediaItem();
        if (item == null) {
            Toast.makeText(this, R.string.lyrics_need_track, Toast.LENGTH_SHORT).show();
            return;
        }
        long trackId;
        try {
            trackId = Long.parseLong(item.mediaId);
        } catch (NumberFormatException exception) {
            Toast.makeText(this, R.string.lyrics_need_track, Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra(MainActivity.EXTRA_SHOW_TRACK_ID, trackId);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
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

    private static String formatTime(long millis) {
        if (millis < 0) {
            millis = 0;
        }
        long totalSeconds = millis / 1000L;
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        return String.format(java.util.Locale.ROOT, "%d:%02d", minutes, seconds);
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
        updateUi();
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
        if (lyricsLiveData != null && lyricsObserver != null) {
            lyricsLiveData.removeObserver(lyricsObserver);
        }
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
