package com.artem389.musicplayer;

import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;

import androidx.appcompat.app.AppCompatActivity;

import com.artem389.musicplayer.data.Statistics;
import com.artem389.musicplayer.data.StatisticsRepository;
import com.artem389.musicplayer.data.Track;
import com.artem389.musicplayer.databinding.ActivityStatisticsBinding;
import com.artem389.musicplayer.databinding.ItemStatRowBinding;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class StatisticsActivity extends AppCompatActivity {
    private ActivityStatisticsBinding binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityStatisticsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        binding.toolbar.setNavigationOnClickListener(v -> finish());

        StatisticsRepository repository = ((MusicPlayerApp) getApplication())
                .getStatisticsRepository();
        repository.load(statistics -> runOnUiThread(() -> {
            if (binding == null || isFinishing() || isDestroyed()) {
                return;
            }
            showStatistics(statistics);
        }));
    }

    private void showStatistics(Statistics statistics) {
        binding.progress.setVisibility(View.GONE);
        binding.scroll.setVisibility(View.VISIBLE);
        binding.summaryRows.removeAllViews();
        addSummaryRow(R.string.statistics_plays, String.valueOf(statistics.totalPlays));
        addSummaryRow(R.string.statistics_skips, String.valueOf(statistics.totalSkips));
        addSummaryRow(
                R.string.statistics_tracks_with_history,
                String.valueOf(statistics.tracksWithHistory)
        );
        addSummaryRow(R.string.statistics_favorites, String.valueOf(statistics.favorites));
        addSummaryRow(R.string.statistics_top_artist, textOrNone(statistics.topArtist));
        addSummaryRow(R.string.statistics_top_genre, textOrNone(statistics.topGenre));

        boolean empty = statistics.totalPlays == 0 && statistics.totalSkips == 0;
        binding.emptyStats.setVisibility(empty ? View.VISIBLE : View.GONE);
        bindMostPlayed(statistics.mostPlayed);
        bindRecent(statistics.recentlyPlayed);
        bindSkipped(statistics.mostSkipped);
    }

    private String textOrNone(String value) {
        return value == null || value.trim().isEmpty()
                ? getString(R.string.statistics_none)
                : value.trim();
    }

    private void addSummaryRow(int labelRes, String value) {
        ItemStatRowBinding row = ItemStatRowBinding.inflate(
                getLayoutInflater(), binding.summaryRows, false
        );
        row.statTitle.setText(labelRes);
        row.statSubtitle.setVisibility(View.GONE);
        row.statValue.setText(value);
        binding.summaryRows.addView(row.getRoot());
    }

    private void bindMostPlayed(List<Track> tracks) {
        binding.topTracksList.removeAllViews();
        binding.topTracksSection.setVisibility(tracks.isEmpty() ? View.GONE : View.VISIBLE);
        for (Track track : tracks) {
            addTrackRow(
                    binding.topTracksList,
                    track.title,
                    track.artist,
                    getResources().getQuantityString(
                            R.plurals.statistics_plays_count,
                            track.playCount,
                            track.playCount
                    )
            );
        }
    }

    private void bindRecent(List<Track> tracks) {
        binding.recentList.removeAllViews();
        binding.recentSection.setVisibility(tracks.isEmpty() ? View.GONE : View.VISIBLE);
        for (Track track : tracks) {
            addTrackRow(
                    binding.recentList,
                    track.title,
                    track.artist,
                    formatLastPlayed(track.lastPlayedAt)
            );
        }
    }

    private void bindSkipped(List<Track> tracks) {
        binding.skippedList.removeAllViews();
        binding.skippedSection.setVisibility(tracks.isEmpty() ? View.GONE : View.VISIBLE);
        for (Track track : tracks) {
            addTrackRow(
                    binding.skippedList,
                    track.title,
                    track.artist,
                    getResources().getQuantityString(
                            R.plurals.statistics_skips_count,
                            track.skipCount,
                            track.skipCount
                    )
            );
        }
    }

    private void addTrackRow(LinearLayout container, String title, String subtitle, String value) {
        ItemStatRowBinding row = ItemStatRowBinding.inflate(getLayoutInflater(), container, false);
        row.statTitle.setText(title == null ? "" : title);
        String artist = subtitle == null ? "" : subtitle;
        row.statSubtitle.setText(artist);
        row.statSubtitle.setVisibility(artist.trim().isEmpty() ? View.GONE : View.VISIBLE);
        row.statValue.setText(value);
        container.addView(row.getRoot());
    }

    private String formatLastPlayed(long time) {
        if (time <= 0) {
            return "";
        }
        Calendar now = Calendar.getInstance();
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(time);
        SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());
        if (sameDay(now, then)) {
            return getString(R.string.statistics_today, timeFormat.format(new Date(time)));
        }
        Calendar yesterday = (Calendar) now.clone();
        yesterday.add(Calendar.DAY_OF_YEAR, -1);
        if (sameDay(yesterday, then)) {
            return getString(R.string.statistics_yesterday, timeFormat.format(new Date(time)));
        }
        SimpleDateFormat dateFormat = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());
        return dateFormat.format(new Date(time));
    }

    private static boolean sameDay(Calendar first, Calendar second) {
        return first.get(Calendar.YEAR) == second.get(Calendar.YEAR)
                && first.get(Calendar.DAY_OF_YEAR) == second.get(Calendar.DAY_OF_YEAR);
    }

    @Override
    protected void onDestroy() {
        binding = null;
        super.onDestroy();
    }
}
