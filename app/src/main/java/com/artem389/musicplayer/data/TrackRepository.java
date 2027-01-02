package com.artem389.musicplayer.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class TrackRepository {
    private static final long SCAN_DEBOUNCE_MS = 1500L;

    public interface WaveCallback {
        void onWaveCandidates(List<Track> tracks);
    }

    public interface TrackCallback {
        void onTrack(Track track);
    }

    public interface TracksCallback {
        void onTracks(List<Track> tracks);
    }

    private final AppDatabase database;
    private final TrackDao trackDao;
    private final AudioScanner audioScanner;
    private final SettingsRepository settingsRepository;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean scanning = new AtomicBoolean(false);
    private final AtomicBoolean scanQueued = new AtomicBoolean(false);
    private final MutableLiveData<Boolean> scanningLiveData = new MutableLiveData<>(false);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile long lastScanAt;

    public TrackRepository(Context context) {
        Context appContext = context.getApplicationContext();
        database = AppDatabase.getInstance(appContext);
        trackDao = database.trackDao();
        audioScanner = new AudioScanner(appContext);
        settingsRepository = new SettingsRepository(appContext);
    }

    public LiveData<List<Track>> observeByCategory(int category) {
        return trackDao.observeByCategory(category);
    }

    public LiveData<List<Track>> observeFiltered(LibraryQuery query) {
        String search = AudioScanner.normalize(query.search == null ? "" : query.search);
        if (search.isEmpty()) {
            return trackDao.observeFiltered(
                    query.category,
                    query.favoritesOnly ? 1 : 0,
                    query.author == null ? "" : query.author,
                    query.dateField,
                    query.dateFrom,
                    query.dateTo,
                    "",
                    query.sortMode
            );
        }
        String ftsQuery = SearchQuery.buildFtsQuery(search);
        if (ftsQuery.isEmpty()) {
            return trackDao.observeFiltered(
                    query.category,
                    query.favoritesOnly ? 1 : 0,
                    query.author == null ? "" : query.author,
                    query.dateField,
                    query.dateFrom,
                    query.dateTo,
                    search,
                    query.sortMode
            );
        }
        return trackDao.observeFilteredFts(
                query.category,
                query.favoritesOnly ? 1 : 0,
                query.author == null ? "" : query.author,
                query.dateField,
                query.dateFrom,
                query.dateTo,
                ftsQuery,
                query.sortMode
        );
    }

    public LiveData<List<String>> observeAuthors() {
        return trackDao.observeAuthors();
    }

    public LiveData<Integer> observeCount(int category) {
        return trackDao.observeCount(category);
    }

    public LiveData<Integer> observeTotal() {
        return trackDao.observeTotal();
    }

    public LiveData<Boolean> observeScanning() {
        return scanningLiveData;
    }

    /**
     * Synchronous scan for import/export flows. Must run on a background thread.
     */
    public List<Track> scanNow() {
        while (!scanning.compareAndSet(false, true)) {
            try {
                Thread.sleep(100L);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        scanningLiveData.postValue(true);
        try {
            Set<String> ignoredExtensions = settingsRepository.getIgnoredExtensions();
            String moveToOtherPattern = settingsRepository.getMoveToOtherPattern();
            List<Track> scanned = audioScanner.scan(ignoredExtensions, moveToOtherPattern);
            if (scanned == null) {
                return null;
            }
            applyScan(scanned, ignoredExtensions, moveToOtherPattern);
            return trackDao.getAllSync();
        } finally {
            scanning.set(false);
            scanningLiveData.postValue(false);
        }
    }

    public void scan() {
        scanInternal(false);
    }

    public void rescan() {
        scanInternal(true);
    }

    private void scanInternal(boolean force) {
        long now = SystemClock.elapsedRealtime();
        if (!force && now - lastScanAt < SCAN_DEBOUNCE_MS) {
            return;
        }
        if (!scanning.compareAndSet(false, true)) {
            // Настройки могли измениться, пока идёт скан. Не теряем повторный
            // запрос: выполним его сразу после текущего с актуальными правилами.
            if (force) {
                scanQueued.set(true);
            }
            return;
        }
        lastScanAt = now;
        scanningLiveData.postValue(true);
        executor.execute(() -> {
            try {
                do {
                    scanQueued.set(false);
                    Set<String> ignoredExtensions = settingsRepository.getIgnoredExtensions();
                    String moveToOtherPattern = settingsRepository.getMoveToOtherPattern();
                    List<Track> scanned = audioScanner.scan(ignoredExtensions, moveToOtherPattern);
                    if (scanned == null) {
                        continue;
                    }
                    Log.d("TrackRepository", "Applying scan, tracks=" + scanned.size());
                    applyScan(scanned, ignoredExtensions, moveToOtherPattern);
                } while (scanQueued.get());
            } finally {
                scanning.set(false);
                scanningLiveData.postValue(false);
                if (scanQueued.getAndSet(false)) {
                    scanInternal(true);
                }
            }
        });
    }

    private void applyScan(
            List<Track> scanned,
            Set<String> ignoredExtensions,
            String moveToOtherPattern
    ) {
        List<Track> existingTracks = trackDao.getAllSync();
        Map<String, Track> existingByKey = new LinkedHashMap<>();
        for (Track track : existingTracks) {
            track.missing = true;
            String extension = AudioScanner.extensionOfFile(track.displayName);
            track.ignored = extension != null && ignoredExtensions.contains(extension);

            Track trackWithUserState = new Track();
            copyMetadata(track, trackWithUserState);
            trackWithUserState.id = track.id;
            trackWithUserState.favorite = track.favorite;
            trackWithUserState.category = track.category;
            trackWithUserState.categoryManual = track.categoryManual;
            trackWithUserState.missing = true;
            trackWithUserState.ignored = track.ignored;
            trackWithUserState.playCount = track.playCount;
            trackWithUserState.skipCount = track.skipCount;
            trackWithUserState.lastPlayedAt = track.lastPlayedAt;
            trackWithUserState.lastSkippedAt = track.lastSkippedAt;
            trackWithUserState.heardCount = track.heardCount;
            trackWithUserState.lastHeardAt = track.lastHeardAt;
            trackWithUserState.waveExcluded = track.waveExcluded;
            existingByKey.put(key(track.volumeName, track.mediaId), trackWithUserState);
        }

        List<Track> newTracks = new ArrayList<>();
        for (Track scannedTrack : scanned) {
            String key = key(scannedTrack.volumeName, scannedTrack.mediaId);
            Track existing = existingByKey.get(key);
            if (existing == null) {
                newTracks.add(scannedTrack);
            } else {
                Track replacement = scannedTrack;
                replacement.id = existing.id;
                replacement.favorite = existing.favorite;
                replacement.categoryManual = existing.categoryManual;
                replacement.category = existing.categoryManual ? existing.category : scannedTrack.category;
                if (AudioScanner.matchesMoveRule(scannedTrack.displayName, moveToOtherPattern)) {
                    replacement.category = Track.CATEGORY_OTHER;
                }
                replacement.missing = false;
                replacement.ignored = false;
                replacement.playCount = existing.playCount;
                replacement.skipCount = existing.skipCount;
                replacement.lastPlayedAt = existing.lastPlayedAt;
                replacement.lastSkippedAt = existing.lastSkippedAt;
                replacement.heardCount = existing.heardCount;
                replacement.lastHeardAt = existing.lastHeardAt;
                replacement.waveExcluded = existing.waveExcluded;
                if ((replacement.genre == null || replacement.genre.trim().isEmpty())
                        && existing.genre != null && !existing.genre.trim().isEmpty()) {
                    replacement.genre = existing.genre;
                }
                existingByKey.put(key, replacement);
            }
        }

        database.runInTransaction(() -> {
            if (!existingByKey.isEmpty()) {
                trackDao.updateAll(new ArrayList<>(existingByKey.values()));
            }
            for (Track track : newTracks) {
                trackDao.insert(track);
            }
        });
    }

    private static void copyMetadata(Track source, Track target) {
        target.mediaId = source.mediaId;
        target.volumeName = source.volumeName;
        target.contentUri = source.contentUri;
        target.title = source.title;
        target.artist = source.artist;
        target.album = source.album;
        target.genre = source.genre;
        target.duration = source.duration;
        target.dateAdded = source.dateAdded;
        target.dateModified = source.dateModified;
        target.size = source.size;
        target.relativePath = source.relativePath;
        target.displayName = source.displayName;
        target.mimeType = source.mimeType;
        target.category = source.category;
        target.sortGroup = source.sortGroup;
        target.sortKey = source.sortKey;
        target.searchText = source.searchText;
    }

    private static String key(String volumeName, long mediaId) {
        return (volumeName == null ? "" : volumeName) + ":" + mediaId;
    }

    public void setFavorite(long trackId, boolean favorite) {
        executor.execute(() -> trackDao.setFavorite(trackId, favorite));
    }

    public void setCategory(long trackId, int category) {
        executor.execute(() -> trackDao.setCategory(trackId, category));
    }

    public void deleteTrack(long trackId) {
        executor.execute(() -> trackDao.deleteById(trackId));
    }

    public void loadWaveCandidates(WaveCallback callback) {
        executor.execute(() -> callback.onWaveCandidates(
                trackDao.getByCategorySync(Track.CATEGORY_MUSIC)
        ));
    }

    public void loadTrack(long trackId, TrackCallback callback) {
        executor.execute(() -> {
            Track track = trackDao.getById(trackId);
            mainHandler.post(() -> callback.onTrack(track));
        });
    }

    public void loadTracksByIds(List<Long> ids, TracksCallback callback) {
        executor.execute(() -> {
            List<Track> tracks = new ArrayList<>();
            if (ids != null) {
                for (Long id : ids) {
                    if (id == null) {
                        continue;
                    }
                    Track track = trackDao.getById(id);
                    if (track != null && !track.missing && !track.ignored
                            && track.category == Track.CATEGORY_MUSIC) {
                        tracks.add(track);
                    }
                }
            }
            mainHandler.post(() -> callback.onTracks(tracks));
        });
    }

    public void recordPlay(long trackId) {
        executor.execute(() -> trackDao.recordPlay(trackId, System.currentTimeMillis()));
    }

    public void recordSkip(long trackId) {
        executor.execute(() -> trackDao.recordSkip(trackId, System.currentTimeMillis()));
    }

    public void recordHeard(long trackId) {
        executor.execute(() -> trackDao.recordHeard(trackId, System.currentTimeMillis()));
    }

    public void setWaveExcluded(long trackId, boolean excluded) {
        executor.execute(() -> trackDao.setWaveExcluded(trackId, excluded));
    }
}
