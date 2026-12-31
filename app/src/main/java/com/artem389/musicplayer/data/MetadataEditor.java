package com.artem389.musicplayer.data;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.MediaStore;

import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.tag.FieldKey;
import org.jaudiotagger.tag.Tag;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

public class MetadataEditor {
    public interface Callback {
        void onComplete();

        void onError(String message);
    }

    private final Context context;
    private final ContentResolver resolver;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public MetadataEditor(Context context) {
        this.context = context.getApplicationContext();
        resolver = this.context.getContentResolver();
    }

    public void apply(
            Track track,
            String newName,
            String title,
            String artist,
            String album,
            Callback callback
    ) {
        new Thread(() -> {
            File temp = null;
            try {
                String extension = extensionOf(track.displayName);
                String suffix = extension.isEmpty() ? ".tmp" : "." + extension;
                temp = File.createTempFile("music-tag-", suffix, context.getCacheDir());
                copyFromUri(Uri.parse(track.contentUri), temp);
                writeTags(temp, title, artist, album);
                copyToUri(temp, Uri.parse(track.contentUri));

                String finalName = track.displayName == null ? "" : track.displayName;
                if (newName != null && !newName.equals(finalName)) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.MediaColumns.DISPLAY_NAME, newName);
                    if (resolver.update(
                            Uri.parse(track.contentUri),
                            values,
                            null,
                            null
                    ) > 0) {
                        finalName = newName;
                    }
                }

                String path = absolutePath(track, finalName);
                if (path != null) {
                    MediaScannerConnection.scanFile(
                            context,
                            new String[]{path},
                            null,
                            (scannedPath, uri) -> mainHandler.post(callback::onComplete)
                    );
                } else {
                    mainHandler.post(callback::onComplete);
                }
            } catch (Exception exception) {
                mainHandler.post(() -> callback.onError(message(exception)));
            } finally {
                if (temp != null) {
                    temp.delete();
                }
            }
        }).start();
    }

    private void writeTags(File file, String title, String artist, String album)
            throws Exception {
        AudioFile audioFile = AudioFileIO.read(file);
        Tag tag = audioFile.getTagOrCreateAndSetDefault();
        if (tag == null) {
            throw new IOException("Файл не поддерживает теги");
        }
        setField(tag, FieldKey.TITLE, title);
        setField(tag, FieldKey.ARTIST, artist);
        setField(tag, FieldKey.ALBUM, album);
        audioFile.commit();
    }

    private static void setField(Tag tag, FieldKey key, String value) throws Exception {
        if (value == null || value.trim().isEmpty()) {
            if (tag.hasField(key)) {
                tag.deleteField(key);
            }
        } else {
            tag.setField(key, value.trim());
        }
    }

    private void copyFromUri(Uri uri, File target) throws IOException {
        try (InputStream in = resolver.openInputStream(uri);
             OutputStream out = new FileOutputStream(target)) {
            if (in == null) {
                throw new IOException("Не удалось открыть файл");
            }
            copy(in, out);
        }
    }

    private void copyToUri(File source, Uri uri) throws IOException {
        try (InputStream in = new FileInputStream(source);
             OutputStream out = resolver.openOutputStream(uri, "wt")) {
            if (out == null) {
                throw new IOException("Не удалось открыть файл для записи");
            }
            copy(in, out);
        }
    }

    private String absolutePath(Track track, String displayName) {
        String relative = track.relativePath == null ? "" : track.relativePath;
        while (relative.startsWith("/")) {
            relative = relative.substring(1);
        }
        String name = displayName == null ? "" : displayName;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            StorageManager storageManager = (StorageManager) context.getSystemService(
                    Context.STORAGE_SERVICE
            );
            if (storageManager != null) {
                for (StorageVolume volume : storageManager.getStorageVolumes()) {
                    String uuid = volume.getUuid();
                    boolean primary = volume.isPrimary();
                    boolean matches = ("external_primary".equals(track.volumeName) && primary)
                            || (track.volumeName != null && track.volumeName.equals(uuid));
                    if (!matches) {
                        continue;
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        File directory = volume.getDirectory();
                        if (directory != null) {
                            return new File(directory, relative + name).getAbsolutePath();
                        }
                    }
                }
            }
        }
        String root = Environment.getExternalStorageDirectory().getAbsolutePath();
        return new File(root, relative + name).getAbsolutePath();
    }

    private static String extensionOf(String displayName) {
        if (displayName == null) {
            return "";
        }
        int dot = displayName.lastIndexOf('.');
        if (dot < 0 || dot == displayName.length() - 1) {
            return "";
        }
        return displayName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[16 * 1024];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        out.flush();
    }

    private static String message(Exception exception) {
        String text = exception.getMessage();
        return text == null || text.trim().isEmpty()
                ? "Не удалось изменить метаданные"
                : text;
    }
}
