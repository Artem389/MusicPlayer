package com.artem389.musicplayer.data;

import android.content.Context;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class StatisticsRepository {
    public interface Callback {
        void onLoaded(Statistics statistics);
    }

    private final TrackDao trackDao;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    public StatisticsRepository(Context context) {
        trackDao = AppDatabase.getInstance(context.getApplicationContext()).trackDao();
    }

    public void load(Callback callback) {
        executor.execute(() -> callback.onLoaded(Statistics.from(trackDao.getAllSync())));
    }
}
