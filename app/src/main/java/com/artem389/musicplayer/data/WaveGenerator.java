package com.artem389.musicplayer.data;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

public final class WaveGenerator {
    private static final long HOUR_MS = 60L * 60L * 1000L;
    private static final long DAY_MS = 24L * HOUR_MS;
    private static final long SKIP_REST_MS = 3L * DAY_MS;
    private static final int SEED_COUNT = 6;
    private static final int RECENT_ARTIST_WINDOW = 8;
    private static final int MAX_PER_ARTIST = 2;
    private static final int MIN_ARTIST_GAP = 2;
    private static final double SEED_ARTIST_BOOST = 1.6;
    private static final double SEED_GENRE_BOOST = 1.25;

    private WaveGenerator() {
    }

    /**
     * Возвращает следующую партию «Волны»: не больше {@code count} треков, без
     * уже стоящих в очереди и недавно поставленных. Пропущенные недавно треки
     * отдыхают, исключённые через «Не для меня» не попадают никогда. Избранное,
     * дослушанное и текущий трек дают образцы, по исполнителям и жанрам которых
     * смешивается партия; исполнители чередуются, пока в библиотеке есть выбор.
     */
    public static List<Track> generate(
            List<Track> candidates,
            Track current,
            Set<Long> excludedIds,
            List<Long> recentIds,
            int count,
            Random random
    ) {
        List<Track> result = new ArrayList<>();
        if (count <= 0) {
            return result;
        }

        long now = System.currentTimeMillis();
        Map<Long, Track> all = new LinkedHashMap<>();
        if (candidates != null) {
            for (Track track : candidates) {
                if (isEligible(track)) {
                    all.put(track.id, track);
                }
            }
        }
        if (all.isEmpty()) {
            return result;
        }

        Map<Long, Track> available = new LinkedHashMap<>();
        Map<Long, Track> resting = new LinkedHashMap<>();
        for (Track track : all.values()) {
            if (excludedIds != null && excludedIds.contains(track.id)) {
                continue;
            }
            if (isResting(track, now)) {
                resting.put(track.id, track);
            } else {
                available.put(track.id, track);
            }
        }
        boolean restingFallback = false;
        Map<Long, Track> pool = available;
        if (pool.isEmpty() && !resting.isEmpty()) {
            pool = resting;
            restingFallback = true;
        }
        if (pool.isEmpty()) {
            return result;
        }

        SeedSets seeds = seedSets(all, current, now, random);
        Map<String, Integer> recentArtists = recentArtists(recentIds, all, current);
        Map<Long, Double> weights = new HashMap<>();
        for (Track track : pool.values()) {
            double weight = baseWeight(track, now);
            if (restingFallback) {
                weight *= 0.05;
            }
            String artist = artistKey(track);
            String genre = genreKey(track);
            if (artist != null && seeds.artists.contains(artist)) {
                weight *= SEED_ARTIST_BOOST;
            }
            if (genre != null && seeds.genres.contains(genre)) {
                weight *= SEED_GENRE_BOOST;
            }
            int recentCount = artist == null ? 0 : countOf(recentArtists, artist);
            if (recentCount > 0) {
                weight /= 1.0 + 0.5 * recentCount;
            }
            weights.put(track.id, weight);
        }

        List<Track> remaining = new ArrayList<>(pool.values());
        Map<String, Integer> artistCounts = new HashMap<>();
        List<String> selectedArtists = new ArrayList<>();
        Track previous = current;
        while (result.size() < count && !remaining.isEmpty()) {
            Track chosen = choose(
                    remaining,
                    weights,
                    artistCounts,
                    selectedArtists,
                    previous,
                    random
            );
            if (chosen == null) {
                break;
            }
            result.add(chosen);
            remaining.remove(chosen);
            String artist = artistKey(chosen);
            if (artist != null) {
                Integer currentCount = artistCounts.get(artist);
                artistCounts.put(artist, currentCount == null ? 1 : currentCount + 1);
            }
            selectedArtists.add(artist == null ? "" : artist);
            if (selectedArtists.size() > MIN_ARTIST_GAP) {
                selectedArtists.remove(0);
            }
            previous = chosen;
        }
        return result;
    }

    private static Track choose(
            List<Track> remaining,
            Map<Long, Double> weights,
            Map<String, Integer> artistCounts,
            List<String> selectedArtists,
            Track previous,
            Random random
    ) {
        for (int mode = 0; mode < 4; mode++) {
            boolean cap = mode < 2;
            boolean gap = mode == 0 || mode == 2;
            double[] choices = new double[remaining.size()];
            double total = 0.0;
            for (int i = 0; i < remaining.size(); i++) {
                Track track = remaining.get(i);
                if (cap && atArtistCap(track, artistCounts)) {
                    continue;
                }
                if (gap && hasArtistGap(track, selectedArtists)) {
                    continue;
                }
                Double stored = weights.get(track.id);
                double weight = stored == null ? 1.0 : stored;
                if (weight <= 0.0) {
                    weight = 0.0001;
                }
                if (previous != null && previous.id != track.id) {
                    if (sameKnownArtist(previous, track)) {
                        weight *= 0.35;
                    }
                    if (sameNonEmpty(previous.album, track.album)) {
                        weight *= 0.5;
                    }
                    if (sameNonEmpty(previous.genre, track.genre)) {
                        weight *= 1.5;
                    }
                }
                choices[i] = weight;
                total += weight;
            }
            if (total <= 0.0) {
                continue;
            }
            double point = random.nextDouble() * total;
            double cumulative = 0.0;
            int lastPositive = -1;
            for (int i = 0; i < choices.length; i++) {
                if (choices[i] <= 0.0) {
                    continue;
                }
                lastPositive = i;
                cumulative += choices[i];
                if (point <= cumulative) {
                    return remaining.get(i);
                }
            }
            if (lastPositive >= 0) {
                return remaining.get(lastPositive);
            }
        }
        return remaining.isEmpty() ? null : remaining.get(0);
    }

    private static boolean atArtistCap(Track track, Map<String, Integer> counts) {
        String artist = artistKey(track);
        if (artist == null) {
            return false;
        }
        Integer count = counts.get(artist);
        return count != null && count >= MAX_PER_ARTIST;
    }

    private static boolean hasArtistGap(Track track, List<String> recentArtists) {
        String artist = artistKey(track);
        return artist != null && recentArtists.contains(artist);
    }

    private static SeedSets seedSets(
            Map<Long, Track> all,
            Track current,
            long now,
            Random random
    ) {
        SeedSets result = new SeedSets();
        Map<Long, Integer> seedPool = new LinkedHashMap<>();
        for (Track track : all.values()) {
            if (isResting(track, now)) {
                continue;
            }
            int weight = 0;
            if (track.favorite) {
                weight += 3;
            }
            if (track.heardCount > 0) {
                weight += 2;
            }
            if (current != null && track.id == current.id) {
                weight += 2;
            }
            if (weight > 0) {
                seedPool.put(track.id, weight);
            }
        }

        Set<String> usedArtists = new HashSet<>();
        if (current != null && current.category == Track.CATEGORY_MUSIC && !current.waveExcluded) {
            addIdentity(result, current);
            String currentArtist = artistKey(current);
            if (currentArtist != null) {
                usedArtists.add(currentArtist);
            }
        }

        for (int i = 0; i < SEED_COUNT && !seedPool.isEmpty(); i++) {
            Map<Long, Integer> eligible = new LinkedHashMap<>();
            int total = 0;
            for (Map.Entry<Long, Integer> entry : seedPool.entrySet()) {
                Track track = all.get(entry.getKey());
                if (track == null) {
                    continue;
                }
                String artist = artistKey(track);
                if (artist != null && usedArtists.contains(artist)) {
                    continue;
                }
                eligible.put(entry.getKey(), entry.getValue());
                total += entry.getValue();
            }
            if (eligible.isEmpty() || total <= 0) {
                break;
            }
            int point = random.nextInt(total);
            Long chosenId = null;
            for (Map.Entry<Long, Integer> entry : eligible.entrySet()) {
                point -= entry.getValue();
                chosenId = entry.getKey();
                if (point < 0) {
                    break;
                }
            }
            if (chosenId == null) {
                break;
            }
            Track seed = all.get(chosenId);
            addIdentity(result, seed);
            String artist = artistKey(seed);
            if (artist != null) {
                usedArtists.add(artist);
            }
            seedPool.remove(chosenId);
        }
        return result;
    }

    private static void addIdentity(SeedSets result, Track track) {
        if (track == null) {
            return;
        }
        String artist = artistKey(track);
        if (artist != null) {
            result.artists.add(artist);
        }
        String genre = genreKey(track);
        if (genre != null) {
            result.genres.add(genre);
        }
    }

    private static Map<String, Integer> recentArtists(
            List<Long> recentIds,
            Map<Long, Track> all,
            Track current
    ) {
        Map<String, Integer> result = new HashMap<>();
        if (recentIds != null) {
            int from = Math.max(0, recentIds.size() - RECENT_ARTIST_WINDOW);
            for (int i = from; i < recentIds.size(); i++) {
                Track track = all.get(recentIds.get(i));
                if (track != null) {
                    addArtistCount(result, track);
                }
            }
        }
        if (current != null) {
            addArtistCount(result, current);
        }
        return result;
    }

    private static void addArtistCount(Map<String, Integer> counts, Track track) {
        String artist = artistKey(track);
        if (artist == null) {
            return;
        }
        Integer current = counts.get(artist);
        counts.put(artist, current == null ? 1 : current + 1);
    }

    private static int countOf(Map<String, Integer> counts, String key) {
        Integer value = counts.get(key);
        return value == null ? 0 : value;
    }

    private static double baseWeight(Track track, long now) {
        double weight = 1.0;
        if (track.favorite) {
            weight *= 4.0;
        }
        weight *= 1.0 + 0.25 * Math.min(track.playCount, 20);
        weight *= 1.0 + 0.10 * Math.min(track.heardCount, 20);
        weight /= 1.0 + 0.6 * Math.min(track.skipCount, 20);
        if (track.lastPlayedAt <= 0) {
            weight *= 1.2;
        } else {
            long age = Math.max(0L, now - track.lastPlayedAt);
            if (age < HOUR_MS) {
                weight *= 0.15;
            } else if (age < DAY_MS) {
                weight *= 0.5;
            } else if (age < 7L * DAY_MS) {
                weight *= 0.85;
            } else {
                weight *= 1.05;
            }
        }
        if (track.lastSkippedAt > 0 && now - track.lastSkippedAt < DAY_MS) {
            weight *= 0.7;
        }
        return weight;
    }

    private static boolean isEligible(Track track) {
        return track != null
                && !track.missing
                && !track.ignored
                && track.category == Track.CATEGORY_MUSIC
                && !track.waveExcluded;
    }

    private static boolean isResting(Track track, long now) {
        if (track.lastSkippedAt <= 0 || track.lastSkippedAt <= track.lastHeardAt) {
            return false;
        }
        long age = now - track.lastSkippedAt;
        return age >= 0 && age < SKIP_REST_MS;
    }

    private static String artistKey(Track track) {
        if (track == null || !MediaClassifier.hasKnownArtist(track.artist)) {
            return null;
        }
        return track.artist.trim().toLowerCase(Locale.ROOT);
    }

    private static String genreKey(Track track) {
        if (track == null || track.genre == null || track.genre.trim().isEmpty()) {
            return null;
        }
        return track.genre.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean sameKnownArtist(Track first, Track second) {
        return MediaClassifier.hasKnownArtist(first.artist)
                && MediaClassifier.hasKnownArtist(second.artist)
                && first.artist.trim().equalsIgnoreCase(second.artist.trim());
    }

    private static boolean sameNonEmpty(String first, String second) {
        return first != null && second != null
                && !first.trim().isEmpty()
                && first.trim().equalsIgnoreCase(second.trim());
    }

    private static final class SeedSets {
        private final Set<String> artists = new HashSet<>();
        private final Set<String> genres = new HashSet<>();
    }
}
