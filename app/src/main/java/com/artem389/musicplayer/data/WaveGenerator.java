package com.artem389.musicplayer.data;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public final class WaveGenerator {
    private static final long HOUR_MS = 60L * 60L * 1000L;
    private static final long DAY_MS = 24L * HOUR_MS;

    private WaveGenerator() {
    }

    /**
     * Возвращает взвешенную случайную перестановку треков: каждый трек
     * попадает в поток один раз, пока не кончится библиотека. Веса учитывают
     * избранное, прослушивания, пропуски, давность запуска, а также соседство
     * исполнителя, альбома и жанра.
     */
    public static List<Track> generate(List<Track> candidates, Track previous, Random random) {
        List<Track> pool = new ArrayList<>();
        if (candidates != null) {
            for (Track track : candidates) {
                if (track != null && !track.missing && !track.ignored
                        && track.category == Track.CATEGORY_MUSIC) {
                    pool.add(track);
                }
            }
        }
        List<Track> result = new ArrayList<>(pool.size());
        long now = System.currentTimeMillis();
        Track last = previous;
        while (!pool.isEmpty()) {
            double total = 0.0;
            double[] weights = new double[pool.size()];
            for (int i = 0; i < pool.size(); i++) {
                Track track = pool.get(i);
                double weight = baseWeight(track, now);
                if (last != null) {
                    if (last.id == track.id) {
                        weight = 0.0;
                    } else {
                        if (sameKnownArtist(last, track)) {
                            weight *= 0.35;
                        }
                        if (sameNonEmpty(last.album, track.album)) {
                            weight *= 0.5;
                        }
                        if (sameNonEmpty(last.genre, track.genre)) {
                            weight *= 1.5;
                        }
                    }
                }
                if (weight > 0.0 && weight < 0.0001) {
                    weight = 0.0001;
                }
                weights[i] = weight;
                total += weight;
            }
            double point = random.nextDouble() * total;
            int chosen = pool.size() - 1;
            double cumulative = 0.0;
            for (int i = 0; i < weights.length; i++) {
                cumulative += weights[i];
                if (point <= cumulative) {
                    chosen = i;
                    break;
                }
            }
            Track track = pool.remove(chosen);
            result.add(track);
            last = track;
        }
        return result;
    }

    private static double baseWeight(Track track, long now) {
        double weight = 1.0;
        if (track.favorite) {
            weight *= 4.0;
        }
        weight *= 1.0 + 0.25 * Math.min(track.playCount, 20);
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
}
