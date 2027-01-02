package com.artem389.musicplayer.data;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Помнит последнюю очередь «Волны» и треки, уже поставленные в текущем круге.
 * Нужна, чтобы после перезапуска вернуть очередь и не повторять недавние треки.
 */
public final class WaveStore {
    public static final int BATCH_SIZE = 30;

    private static final String PREFS = "wave_state";
    private static final String KEY_QUEUE = "queue";
    private static final String KEY_RECENT = "recent";
    private static final String KEY_CURRENT = "current";
    private static final String KEY_ACTIVE = "active";
    private static final int MAX_RECENT = 5000;

    private final SharedPreferences preferences;

    public WaveStore(Context context) {
        preferences = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public synchronized List<Long> getQueueIds() {
        return parse(preferences.getString(KEY_QUEUE, ""));
    }

    public synchronized List<Long> getRecentIds() {
        return parse(preferences.getString(KEY_RECENT, ""));
    }

    public synchronized long getCurrentId() {
        return preferences.getLong(KEY_CURRENT, 0L);
    }

    public synchronized boolean isActive() {
        return preferences.getBoolean(KEY_ACTIVE, false);
    }

    public synchronized void setActive(boolean active) {
        preferences.edit().putBoolean(KEY_ACTIVE, active).apply();
    }

    public synchronized void saveQueue(List<Long> queue, long currentId, boolean active) {
        preferences.edit()
                .putString(KEY_QUEUE, join(queue))
                .putLong(KEY_CURRENT, currentId)
                .putBoolean(KEY_ACTIVE, active)
                .apply();
    }

    public synchronized void saveCurrent(long currentId, boolean active) {
        preferences.edit()
                .putLong(KEY_CURRENT, currentId)
                .putBoolean(KEY_ACTIVE, active)
                .apply();
    }

    /**
     * Следующая партия: треки из очереди и текущего круга не повторяются.
     * Если круг прошёл всю библиотеку, история очищается и начинается новый.
     */
    public synchronized List<Track> nextBatch(
            List<Track> candidates,
            Track current,
            Set<Long> upcomingIds,
            int count,
            Random random
    ) {
        if (candidates == null || candidates.isEmpty() || count <= 0) {
            return new ArrayList<>();
        }
        Set<Long> candidateIds = new HashSet<>();
        for (Track track : candidates) {
            if (track != null) {
                candidateIds.add(track.id);
            }
        }

        List<Long> recent = filterIds(getRecentIds(), candidateIds);
        List<Long> upcoming = new ArrayList<>();
        if (upcomingIds != null) {
            for (Long id : upcomingIds) {
                if (id != null && candidateIds.contains(id)) {
                    upcoming.add(id);
                }
            }
        }

        Set<Long> excluded = new HashSet<>(recent);
        excluded.addAll(upcoming);
        if (current != null) {
            excluded.add(current.id);
        }
        List<Track> batch = WaveGenerator.generate(
                candidates,
                current,
                excluded,
                recent,
                count,
                random
        );

        if (batch.isEmpty() && !recent.isEmpty()) {
            // Текущий круг прошёл библиотеку. Начинаем новый, но ещё не
            // проигранную очередь не дублируем.
            List<Long> nextRecent = new ArrayList<>(upcoming);
            Set<Long> nextExcluded = new HashSet<>(nextRecent);
            if (current != null) {
                nextExcluded.add(current.id);
            }
            batch = WaveGenerator.generate(
                    candidates,
                    current,
                    nextExcluded,
                    nextRecent,
                    count,
                    random
            );
            recent = nextRecent;
        }

        if (!batch.isEmpty()) {
            LinkedHashSet<Long> merged = new LinkedHashSet<>(recent);
            for (Track track : batch) {
                merged.add(track.id);
            }
            recent = new ArrayList<>(merged);
        }
        if (recent.size() > MAX_RECENT) {
            recent = new ArrayList<>(recent.subList(recent.size() - MAX_RECENT, recent.size()));
        }
        saveRecent(recent);
        return batch;
    }

    private void saveRecent(List<Long> recent) {
        preferences.edit().putString(KEY_RECENT, join(recent)).apply();
    }

    private static List<Long> filterIds(List<Long> ids, Set<Long> allowed) {
        List<Long> result = new ArrayList<>();
        for (Long id : ids) {
            if (id != null && allowed.contains(id)) {
                result.add(id);
            }
        }
        return result;
    }

    private static String join(List<Long> ids) {
        StringBuilder builder = new StringBuilder();
        if (ids != null) {
            for (Long id : ids) {
                if (id == null || id <= 0) {
                    continue;
                }
                if (builder.length() > 0) {
                    builder.append(',');
                }
                builder.append(id);
            }
        }
        return builder.toString();
    }

    private static List<Long> parse(String value) {
        List<Long> result = new ArrayList<>();
        if (value == null || value.trim().isEmpty()) {
            return result;
        }
        String[] parts = value.split(",");
        for (String part : parts) {
            try {
                long id = Long.parseLong(part.trim());
                if (id > 0) {
                    result.add(id);
                }
            } catch (NumberFormatException ignored) {
                // Повреждённый идентификатор пропускаем.
            }
        }
        return result;
    }
}
