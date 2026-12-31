package com.artem389.musicplayer.data;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.util.List;
import java.util.Locale;

public final class EmbeddedLyricsReader {
    private static final String TAG = "EmbeddedLyricsReader";

    private EmbeddedLyricsReader() {
    }

    public static Lyrics read(Context context, Track track) {
        if (context == null || track == null || track.contentUri == null) {
            return null;
        }
        Uri uri;
        String mimeType;
        String fileName;
        try {
            uri = Uri.parse(track.contentUri);
            mimeType = track.mimeType == null
                    ? ""
                    : track.mimeType.toLowerCase(Locale.ROOT);
            fileName = track.displayName == null
                    ? ""
                    : track.displayName.toLowerCase(Locale.ROOT);
        } catch (RuntimeException exception) {
            Log.w(TAG, "Invalid track data", exception);
            return null;
        }

        String text;
        try {
            if (isMp3(mimeType, fileName)) {
                text = readWithStream(context, uri, Format.MP3);
            } else if (isFlac(mimeType, fileName)) {
                text = readWithStream(context, uri, Format.FLAC);
            } else if (isOgg(mimeType, fileName)) {
                text = readWithStream(context, uri, Format.OGG);
            } else if (isMp4(mimeType, fileName)) {
                text = readWithChannel(context, uri);
            } else {
                return null;
            }
        } catch (IOException | RuntimeException exception) {
            Log.w(TAG, "Embedded lyrics unavailable for " + track.contentUri, exception);
            return null;
        }

        if (text == null || text.trim().isEmpty()) {
            return null;
        }
        Lyrics lyrics = new Lyrics();
        lyrics.trackId = track.id;
        lyrics.source = "tag";
        lyrics.lrclibId = 0L;
        lyrics.updatedAt = System.currentTimeMillis();
        List<LrcParser.Line> timed = LrcParser.parseTimed(text);
        if (timed.isEmpty()) {
            lyrics.plainText = text.trim();
            lyrics.syncedText = "";
        } else {
            lyrics.syncedText = text.trim();
            lyrics.plainText = LrcParser.toPlainText(text).trim();
        }
        return lyrics;
    }

    private static String readWithStream(Context context, Uri uri, Format format)
            throws IOException {
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) {
                return null;
            }
            if (format == Format.MP3) {
                return EmbeddedLyricsParser.readId3v2(input);
            }
            if (format == Format.FLAC) {
                return EmbeddedLyricsParser.readFlac(input);
            }
            return EmbeddedLyricsParser.readOgg(input);
        }
    }

    private static String readWithChannel(Context context, Uri uri) throws IOException {
        ParcelFileDescriptor descriptor = context.getContentResolver().openFileDescriptor(uri, "r");
        if (descriptor == null) {
            return null;
        }
        try (ParcelFileDescriptor.AutoCloseInputStream input =
                     new ParcelFileDescriptor.AutoCloseInputStream(descriptor)) {
            FileChannel channel = input.getChannel();
            return EmbeddedLyricsParser.readMp4(channel);
        }
    }

    private static boolean isMp3(String mimeType, String fileName) {
        return mimeType.contains("mpeg")
                || mimeType.contains("mp3")
                || fileName.endsWith(".mp3");
    }

    private static boolean isFlac(String mimeType, String fileName) {
        return mimeType.contains("flac") || fileName.endsWith(".flac");
    }

    private static boolean isOgg(String mimeType, String fileName) {
        return mimeType.contains("ogg")
                || mimeType.contains("opus")
                || fileName.endsWith(".ogg")
                || fileName.endsWith(".oga")
                || fileName.endsWith(".opus");
    }

    private static boolean isMp4(String mimeType, String fileName) {
        return mimeType.contains("mp4")
                || mimeType.contains("m4a")
                || fileName.endsWith(".m4a")
                || fileName.endsWith(".mp4");
    }

    private enum Format {
        MP3,
        FLAC,
        OGG
    }
}
