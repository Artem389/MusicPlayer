package com.artem389.musicplayer.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.LiveData;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class LyricsRepository {
    public interface FetchListener {
        void onResult(Lyrics lyrics, String error);
    }

    private final Context context;
    private final LyricsDao lyricsDao;
    private final TrackDao trackDao;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public LyricsRepository(Context context) {
        this.context = context.getApplicationContext();
        AppDatabase database = AppDatabase.getInstance(this.context);
        lyricsDao = database.lyricsDao();
        trackDao = database.trackDao();
    }

    public LiveData<Lyrics> observe(long trackId) {
        return lyricsDao.observe(trackId);
    }

    public void save(long trackId, String source, String plainText, String syncedText, long lrclibId) {
        executor.execute(() -> {
            Lyrics lyrics = new Lyrics();
            lyrics.trackId = trackId;
            lyrics.source = source;
            lyrics.plainText = plainText;
            lyrics.syncedText = syncedText;
            lyrics.lrclibId = lrclibId;
            lyrics.updatedAt = System.currentTimeMillis();
            lyricsDao.upsert(lyrics);
        });
    }

    public void saveLrc(long trackId, String lrc) {
        String synced = lrc == null ? "" : lrc.trim();
        save(trackId, "lrc", LrcParser.toPlainText(synced), synced, 0L);
    }

    public void loadEmbedded(long trackId, FetchListener listener) {
        executor.execute(() -> {
            try {
                Lyrics existing = lyricsDao.get(trackId);
                if (hasText(existing)) {
                    mainHandler.post(() -> listener.onResult(existing, null));
                    return;
                }
                Track track = trackDao.getById(trackId);
                if (track == null) {
                    mainHandler.post(() -> listener.onResult(null, null));
                    return;
                }
                Lyrics lyrics = EmbeddedLyricsReader.read(context, track);
                if (lyrics == null) {
                    mainHandler.post(() -> listener.onResult(null, null));
                    return;
                }
                lyricsDao.upsert(lyrics);
                mainHandler.post(() -> listener.onResult(lyrics, null));
            } catch (Exception exception) {
                mainHandler.post(() -> listener.onResult(null, null));
            }
        });
    }

    private static boolean hasText(Lyrics lyrics) {
        return lyrics != null
                && ((lyrics.plainText != null && !lyrics.plainText.trim().isEmpty())
                || (lyrics.syncedText != null && !lyrics.syncedText.trim().isEmpty()));
    }

    public void fetchFromLrclib(long trackId, FetchListener listener) {
        executor.execute(() -> {
            try {
                Track track = trackDao.getById(trackId);
                if (track == null) {
                    mainHandler.post(() -> listener.onResult(null, "Трек не найден"));
                    return;
                }
                Lyrics lyrics = LrclibClient.fetch(track);
                if (lyrics == null) {
                    mainHandler.post(() -> listener.onResult(null, null));
                    return;
                }
                lyrics.trackId = trackId;
                lyricsDao.upsert(lyrics);
                mainHandler.post(() -> listener.onResult(lyrics, null));
            } catch (Exception exception) {
                String message = exception.getMessage();
                mainHandler.post(() -> listener.onResult(null,
                        message == null ? "Не удалось получить текст" : message));
            }
        });
    }
}
