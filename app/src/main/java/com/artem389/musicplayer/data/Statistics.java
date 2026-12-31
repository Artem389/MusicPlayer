package com.artem389.musicplayer.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class Statistics {
    private static final int TOP_TRACKS_LIMIT = 10;
    private static final int RECENT_LIMIT = 10;
    private static final int SKIPPED_LIMIT = 5;

    public int totalPlays;
    public int totalSkips;
    public int tracksWithHistory;
    public int favorites;
    public String topArtist = "";
    public String topGenre = "";
    public List<Track> mostPlayed = new ArrayList<>();
    public List<Track> recentlyPlayed = new ArrayList<>();
    public List<Track> mostSkipped = new ArrayList<>();

    public static Statistics from(List<Track> allTracks) {
        Statistics statistics = new Statistics();
        List<Track> tracks = new ArrayList<>();
        if (allTracks != null) {
            for (Track track : allTracks) {
                if (track != null && !track.missing && !track.ignored) {
                    tracks.add(track);
                }
            }
        }

        Map<String, String> artistNames = new LinkedHashMap<>();
        Map<String, Integer> artistPlays = new LinkedHashMap<>();
        Map<String, String> genreNames = new LinkedHashMap<>();
        Map<String, Integer> genrePlays = new LinkedHashMap<>();

        for (Track track : tracks) {
            if (track.favorite) {
                statistics.favorites++;
            }
            statistics.totalPlays += track.playCount;
            statistics.totalSkips += track.skipCount;
            if (track.playCount > 0 || track.skipCount > 0) {
                statistics.tracksWithHistory++;
            }
            if (track.playCount <= 0) {
                continue;
            }
            if (MediaClassifier.hasKnownArtist(track.artist)) {
                addCount(artistNames, artistPlays, track.artist.trim(), track.playCount);
            }
            if (track.genre != null && !track.genre.trim().isEmpty()) {
                addCount(genreNames, genrePlays, track.genre.trim(), track.playCount);
            }
        }
        statistics.topArtist = topName(artistNames, artistPlays);
        statistics.topGenre = topName(genreNames, genrePlays);

        List<Track> played = new ArrayList<>();
        List<Track> recent = new ArrayList<>();
        List<Track> skipped = new ArrayList<>();
        for (Track track : tracks) {
            if (track.playCount > 0) {
                played.add(track);
            }
            if (track.lastPlayedAt > 0) {
                recent.add(track);
            }
            if (track.skipCount > 0) {
                skipped.add(track);
            }
        }
        Collections.sort(played, new Comparator<Track>() {
            @Override
            public int compare(Track first, Track second) {
                int result = Integer.compare(second.playCount, first.playCount);
                return result != 0
                        ? result
                        : Long.compare(second.lastPlayedAt, first.lastPlayedAt);
            }
        });
        Collections.sort(recent, new Comparator<Track>() {
            @Override
            public int compare(Track first, Track second) {
                return Long.compare(second.lastPlayedAt, first.lastPlayedAt);
            }
        });
        Collections.sort(skipped, new Comparator<Track>() {
            @Override
            public int compare(Track first, Track second) {
                int result = Integer.compare(second.skipCount, first.skipCount);
                return result != 0
                        ? result
                        : Long.compare(second.lastSkippedAt, first.lastSkippedAt);
            }
        });
        statistics.mostPlayed = limit(played, TOP_TRACKS_LIMIT);
        statistics.recentlyPlayed = limit(recent, RECENT_LIMIT);
        statistics.mostSkipped = limit(skipped, SKIPPED_LIMIT);
        return statistics;
    }

    private static void addCount(
            Map<String, String> names,
            Map<String, Integer> counts,
            String name,
            int amount
    ) {
        String key = name.toLowerCase(Locale.ROOT);
        if (!names.containsKey(key)) {
            names.put(key, name);
        }
        Integer current = counts.get(key);
        counts.put(key, current == null ? amount : current + amount);
    }

    private static String topName(Map<String, String> names, Map<String, Integer> counts) {
        String bestKey = null;
        int best = 0;
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (entry.getValue() > best) {
                best = entry.getValue();
                bestKey = entry.getKey();
            }
        }
        return bestKey == null ? "" : names.get(bestKey);
    }

    private static List<Track> limit(List<Track> tracks, int limit) {
        if (tracks.size() <= limit) {
            return tracks;
        }
        return new ArrayList<>(tracks.subList(0, limit));
    }
}
