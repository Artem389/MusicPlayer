package com.artem389.musicplayer;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.artem389.musicplayer.data.LrcParser;
import com.artem389.musicplayer.data.Lyrics;
import com.artem389.musicplayer.data.LyricsRepository;
import com.artem389.musicplayer.databinding.ActivityLyricsBinding;
import com.artem389.musicplayer.playback.PlaybackHelper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public class LyricsActivity extends AppCompatActivity {
    public static final String EXTRA_TRACK_ID = "track_id";
    public static final String EXTRA_TITLE = "track_title";
    public static final String EXTRA_ARTIST = "track_artist";
    public static final String EXTRA_DURATION = "track_duration";

    private ActivityLyricsBinding binding;
    private LyricsRepository lyricsRepository;
    private long trackId;

    private final ActivityResultLauncher<String[]> lrcPicker =
            registerForActivityResult(
                    new ActivityResultContracts.OpenDocument(),
                    uri -> {
                        if (uri != null) {
                            importLrc(uri);
                        }
                    }
            );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityLyricsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        trackId = getIntent().getLongExtra(EXTRA_TRACK_ID, -1L);
        if (trackId <= 0) {
            finish();
            return;
        }

        binding.toolbar.setNavigationOnClickListener(v -> finish());
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        String artist = getIntent().getStringExtra(EXTRA_ARTIST);
        binding.trackTitle.setText(title == null || title.isEmpty()
                ? getString(R.string.lyrics_title)
                : title);
        binding.trackArtist.setText(artist == null || artist.isEmpty()
                ? getString(R.string.lyrics_artist_unknown)
                : artist);
        binding.duration.setText(PlaybackHelper.formatDuration(
                getIntent().getLongExtra(EXTRA_DURATION, 0L)
        ));
        binding.showInListButton.setOnClickListener(v -> showInList());

        lyricsRepository = ((MusicPlayerApp) getApplication()).getLyricsRepository();
        lyricsRepository.observe(trackId).observe(this, this::showLyrics);
        lyricsRepository.loadEmbedded(trackId, (lyrics, error) -> {
            // LiveData обновится после сохранения встроенного текста.
        });

        binding.findLyricsButton.setOnClickListener(v -> findLyrics());
        binding.pickLrcButton.setOnClickListener(v ->
                lrcPicker.launch(new String[]{"*/*"})
        );
    }

    private void showLyrics(Lyrics lyrics) {
        if (binding == null) {
            return;
        }
        if (lyrics == null) {
            binding.lyricsText.setText(R.string.lyrics_not_loaded);
            binding.sourceText.setText("");
            return;
        }
        String text = lyrics.plainText;
        if (text == null || text.trim().isEmpty()) {
            text = LrcParser.toPlainText(lyrics.syncedText);
        }
        if (text == null || text.trim().isEmpty()) {
            text = getString(R.string.lyrics_not_loaded);
        }
        binding.lyricsText.setText(text);
        binding.sourceText.setText(sourceLabel(lyrics.source));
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

    private void showInList() {
        if (trackId <= 0) {
            Toast.makeText(this, R.string.lyrics_need_track, Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra(MainActivity.EXTRA_SHOW_TRACK_ID, trackId);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }

    private void findLyrics() {
        binding.findLyricsButton.setEnabled(false);
        binding.pickLrcButton.setEnabled(false);
        binding.progress.setVisibility(View.VISIBLE);
        lyricsRepository.fetchFromLrclib(trackId, (lyrics, error) -> {
            if (isFinishing()) {
                return;
            }
            binding.progress.setVisibility(View.GONE);
            binding.findLyricsButton.setEnabled(true);
            binding.pickLrcButton.setEnabled(true);
            if (error != null) {
                Toast.makeText(this, error, Toast.LENGTH_LONG).show();
                return;
            }
            if (lyrics == null) {
                Toast.makeText(this, R.string.lyrics_not_found, Toast.LENGTH_SHORT).show();
                return;
            }
            Toast.makeText(this, R.string.lyrics_saved, Toast.LENGTH_SHORT).show();
        });
    }

    private void importLrc(Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (in == null) {
                throw new IllegalStateException("input stream is null");
            }
            byte[] buffer = new byte[8 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            String lrc = out.toString(StandardCharsets.UTF_8.name());
            if (lrc.trim().isEmpty()) {
                Toast.makeText(this, R.string.lyrics_file_error, Toast.LENGTH_SHORT).show();
                return;
            }
            lyricsRepository.saveLrc(trackId, lrc);
            Toast.makeText(this, R.string.lyrics_saved, Toast.LENGTH_SHORT).show();
        } catch (Exception exception) {
            Toast.makeText(this, R.string.lyrics_file_error, Toast.LENGTH_SHORT).show();
        }
    }
}
