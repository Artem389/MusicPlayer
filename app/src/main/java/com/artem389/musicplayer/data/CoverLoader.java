package com.artem389.musicplayer.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.content.res.ColorStateList;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import androidx.core.content.ContextCompat;

import com.artem389.musicplayer.R;

import java.io.IOException;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class CoverLoader {
    private static volatile CoverLoader instance;

    private final Context context;
    private final ExecutorService executor = Executors.newFixedThreadPool(3);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> cache = new LruCache<>(32);
    private final Set<String> noArtwork = Collections.newSetFromMap(new ConcurrentHashMap<>());

    private CoverLoader(Context context) {
        this.context = context.getApplicationContext();
    }

    public static CoverLoader get(Context context) {
        if (instance == null) {
            synchronized (CoverLoader.class) {
                if (instance == null) {
                    instance = new CoverLoader(context);
                }
            }
        }
        return instance;
    }

    public void load(String uriString, ImageView imageView) {
        if (imageView == null) {
            return;
        }
        if (uriString == null || uriString.isEmpty()) {
            showPlaceholder(imageView);
            return;
        }

        imageView.setTag(uriString);
        Bitmap cached = cache.get(uriString);
        if (cached != null) {
            imageView.setImageTintList(null);
            imageView.setImageBitmap(cached);
            return;
        }
        if (noArtwork.contains(uriString)) {
            showPlaceholder(imageView);
            return;
        }

        showPlaceholder(imageView);
        executor.execute(() -> {
            Bitmap bitmap = extract(context, uriString);
            if (bitmap == null) {
                noArtwork.add(uriString);
            } else {
                cache.put(uriString, bitmap);
            }
            mainHandler.post(() -> {
                if (!uriString.equals(imageView.getTag())) {
                    return;
                }
                if (bitmap != null) {
                    imageView.setImageTintList(null);
                    imageView.setImageBitmap(bitmap);
                } else {
                    showPlaceholder(imageView);
                }
            });
        });
    }

    private void showPlaceholder(ImageView imageView) {
        imageView.setImageResource(R.drawable.ic_music_note);
        imageView.setImageTintList(ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.text_secondary)
        ));
    }

    private static Bitmap extract(Context context, String uriString) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(context, Uri.parse(uriString));
            byte[] artwork = retriever.getEmbeddedPicture();
            if (artwork == null || artwork.length == 0) {
                return null;
            }
            return BitmapFactory.decodeByteArray(artwork, 0, artwork.length);
        } catch (RuntimeException exception) {
            return null;
        } finally {
            try {
                retriever.release();
            } catch (IOException | RuntimeException ignored) {
                // Nothing useful can be done here.
            }
        }
    }
}
