package com.artem389.musicplayer.data;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class AudioScanner {
    private static final Pattern SITE_SUFFIX = Pattern.compile(
            "(?i)\\s*[\\(\\[][^()\\[\\]]*\\.(?:net|com|org|ru|me|io|cc|fm|info|biz|top|tv)"
                    + "[^()\\[\\]]*[\\)\\]]\\s*$"
    );

    private final Context context;

    public AudioScanner(Context context) {
        this.context = context.getApplicationContext();
    }

    /**
     * Returns null when MediaStore could not be queried, so the caller can keep
     * the existing library instead of marking every track as missing.
     */
    public List<Track> scan(Set<String> ignoredExtensions, String moveToOtherPattern) {
        Uri collection = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ? MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;

        List<String> columns = new ArrayList<>();
        columns.add(MediaStore.Audio.Media._ID);
        columns.add(MediaStore.Audio.Media.DISPLAY_NAME);
        columns.add(MediaStore.Audio.Media.TITLE);
        columns.add(MediaStore.Audio.Media.ARTIST);
        columns.add(MediaStore.Audio.Media.ALBUM);
        columns.add(MediaStore.Audio.Media.DURATION);
        columns.add(MediaStore.Audio.Media.DATE_ADDED);
        columns.add(MediaStore.Audio.Media.DATE_MODIFIED);
        columns.add(MediaStore.Audio.Media.SIZE);
        columns.add(MediaStore.Audio.Media.MIME_TYPE);
        columns.add(MediaStore.Audio.Media.IS_MUSIC);
        columns.add(MediaStore.Audio.Media.IS_RINGTONE);
        columns.add(MediaStore.Audio.Media.IS_ALARM);
        columns.add(MediaStore.Audio.Media.IS_NOTIFICATION);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            columns.add(MediaStore.MediaColumns.VOLUME_NAME);
            columns.add(MediaStore.MediaColumns.RELATIVE_PATH);
        } else {
            @SuppressWarnings("deprecation")
            String dataColumn = MediaStore.MediaColumns.DATA;
            columns.add(dataColumn);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            columns.add(MediaStore.MediaColumns.GENRE);
        }

        String[] projection = columns.toArray(new String[0]);
        ContentResolver resolver = context.getContentResolver();
        Cursor cursor = null;
        try {
            cursor = resolver.query(
                    collection,
                    projection,
                    null,
                    null,
                    MediaStore.Audio.Media.DEFAULT_SORT_ORDER
            );
            if (cursor == null) {
                Log.w("AudioScanner", "MediaStore query returned null");
                return null;
            }
            Log.d("AudioScanner", "query uri=" + collection + " count=" + cursor.getCount()
                    + " columns=" + java.util.Arrays.toString(projection));

            List<Track> result = new ArrayList<>();
            while (cursor.moveToNext()) {
                long mediaId = getLong(cursor, MediaStore.Audio.Media._ID, -1L);
                if (mediaId < 0) {
                    continue;
                }

                String displayName = getString(cursor, MediaStore.Audio.Media.DISPLAY_NAME);
                String extension = extensionOf(displayName);
                if (ignoredExtensions != null && ignoredExtensions.contains(extension)) {
                    continue;
                }

                String baseName = baseName(displayName);
                String cleanBaseName = stripSiteSuffix(baseName);
                String rawTitle = getString(cursor, MediaStore.Audio.Media.TITLE);
                String cleanRawTitle = rawTitle == null ? null : stripSiteSuffix(rawTitle.trim());
                boolean titleFallback = cleanRawTitle == null
                        || cleanRawTitle.isEmpty()
                        || cleanRawTitle.equalsIgnoreCase(baseName)
                        || cleanRawTitle.equalsIgnoreCase(cleanBaseName);
                String title = titleFallback ? cleanBaseName : cleanRawTitle;
                if (title == null || title.trim().isEmpty()) {
                    title = "Без названия";
                }

                String rawArtist = getString(cursor, MediaStore.Audio.Media.ARTIST);
                boolean artistFallback = !MediaClassifier.hasKnownArtist(rawArtist);
                String artist = artistFallback ? "Неизвестный исполнитель" : rawArtist;

                String rawAlbum = getString(cursor, MediaStore.Audio.Media.ALBUM);
                boolean albumFallback = rawAlbum == null || rawAlbum.trim().isEmpty();
                String album = albumFallback ? "" : rawAlbum;

                String genre = null;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    genre = getString(cursor, MediaStore.MediaColumns.GENRE);
                }

                long duration = getLong(cursor, MediaStore.Audio.Media.DURATION, 0L);
                long dateAddedSeconds = getLong(cursor, MediaStore.Audio.Media.DATE_ADDED, 0L);
                long dateModifiedSeconds = getLong(cursor, MediaStore.Audio.Media.DATE_MODIFIED, 0L);
                long size = getLong(cursor, MediaStore.Audio.Media.SIZE, 0L);
                String mimeType = getString(cursor, MediaStore.Audio.Media.MIME_TYPE);
                boolean isMusic = getLong(cursor, MediaStore.Audio.Media.IS_MUSIC, 0L) != 0;
                boolean isRingtone = getLong(cursor, MediaStore.Audio.Media.IS_RINGTONE, 0L) != 0;
                boolean isAlarm = getLong(cursor, MediaStore.Audio.Media.IS_ALARM, 0L) != 0;
                boolean isNotification = getLong(cursor, MediaStore.Audio.Media.IS_NOTIFICATION, 0L) != 0;

                String volumeName;
                String relativePath;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    volumeName = getString(cursor, MediaStore.MediaColumns.VOLUME_NAME);
                    relativePath = getString(cursor, MediaStore.MediaColumns.RELATIVE_PATH);
                } else {
                    volumeName = "external";
                    @SuppressWarnings("deprecation")
                    String data = getString(cursor, MediaStore.MediaColumns.DATA);
                    relativePath = data == null ? "" : parentPath(data);
                }
                if (volumeName == null || volumeName.trim().isEmpty()) {
                    volumeName = "external";
                }
                if (relativePath == null) {
                    relativePath = "";
                }

                Uri volumeUri = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                        ? MediaStore.Audio.Media.getContentUri(volumeName)
                        : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
                String contentUri = ContentUris.withAppendedId(volumeUri, mediaId).toString();

                if (titleFallback || artistFallback || albumFallback) {
                    EmbeddedTags tags = extractEmbeddedTags(contentUri);
                    if (titleFallback && tags.title != null && !tags.title.trim().isEmpty()) {
                        title = tags.title.trim();
                    }
                    if (artistFallback && MediaClassifier.hasKnownArtist(tags.artist)) {
                        artist = tags.artist.trim();
                    }
                    if (albumFallback && tags.album != null && !tags.album.trim().isEmpty()) {
                        album = tags.album.trim();
                    }
                    if ((genre == null || genre.trim().isEmpty())
                            && tags.genre != null && !tags.genre.trim().isEmpty()) {
                        genre = tags.genre.trim();
                    }
                }

                if (!MediaClassifier.hasKnownArtist(artist)) {
                    String[] split = splitArtistTitle(title);
                    if (split == null) {
                        split = splitArtistTitle(cleanBaseName);
                    }
                    if (split != null) {
                        artist = split[0];
                        title = split[1];
                    }
                }

                int category = MediaClassifier.classify(
                        title,
                        artist,
                        album,
                        displayName,
                        duration,
                        isMusic,
                        isRingtone,
                        isAlarm,
                        isNotification
                );
                if (matchesMoveRule(displayName, moveToOtherPattern)) {
                    category = Track.CATEGORY_OTHER;
                }

                Track track = new Track();
                track.mediaId = mediaId;
                track.volumeName = volumeName;
                track.contentUri = contentUri;
                track.title = title;
                track.artist = artist;
                track.album = album;
                track.genre = genre == null ? "" : genre.trim();
                track.duration = duration;
                track.dateAdded = dateAddedSeconds * 1000L;
                track.dateModified = dateModifiedSeconds * 1000L;
                track.size = size;
                track.relativePath = relativePath;
                track.displayName = displayName == null ? "" : displayName;
                track.mimeType = mimeType == null ? "" : mimeType;
                track.category = category;
                track.missing = false;
                track.ignored = false;
                track.sortKey = normalize(title);
                track.sortGroup = groupOf(title);
                track.searchText = normalize(title + " " + artist + " " + album);
                result.add(track);
            }
            Log.d("AudioScanner", "MediaStore scan finished: " + result.size());
            return result;
        } catch (SecurityException | IllegalArgumentException exception) {
            Log.e("AudioScanner", "MediaStore scan failed", exception);
            return null;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    private EmbeddedTags extractEmbeddedTags(String contentUri) {
        EmbeddedTags tags = new EmbeddedTags();
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(context, Uri.parse(contentUri));
            tags.title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            tags.artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            tags.album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            tags.genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE);
        } catch (RuntimeException exception) {
            Log.w("AudioScanner", "Embedded tags unavailable for " + contentUri, exception);
        } finally {
            try {
                retriever.release();
            } catch (IOException | RuntimeException ignored) {
                // Nothing useful can be done here.
            }
        }
        return tags;
    }

    private static class EmbeddedTags {
        String title;
        String artist;
        String album;
        String genre;
    }

    private static String getString(Cursor cursor, String column) {
        int index = cursor.getColumnIndex(column);
        if (index < 0) {
            return null;
        }
        return cursor.getString(index);
    }

    private static long getLong(Cursor cursor, String column, long fallback) {
        int index = cursor.getColumnIndex(column);
        if (index < 0) {
            return fallback;
        }
        try {
            return cursor.getLong(index);
        } catch (RuntimeException exception) {
            return fallback;
        }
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

    public static String baseName(String displayName) {
        if (displayName == null) {
            return "";
        }
        int dot = displayName.lastIndexOf('.');
        return dot > 0 ? displayName.substring(0, dot) : displayName;
    }

    public static String stripSiteSuffix(String value) {
        if (value == null) {
            return "";
        }
        String result = value.trim();
        while (true) {
            Matcher matcher = SITE_SUFFIX.matcher(result);
            if (!matcher.find()) {
                return result;
            }
            result = result.substring(0, matcher.start()).trim();
        }
    }

    public static String[] splitArtistTitle(String value) {
        if (value == null) {
            return null;
        }
        String separator = null;
        int index = -1;
        for (String candidate : new String[]{" - ", " – ", " — "}) {
            int position = value.indexOf(candidate);
            if (position > 0 && (index < 0 || position < index)) {
                index = position;
                separator = candidate;
            }
        }
        if (separator == null) {
            return null;
        }
        String artist = value.substring(0, index).trim();
        String title = value.substring(index + separator.length()).trim();
        if (artist.isEmpty() || title.isEmpty()
                || !MediaClassifier.hasLetter(artist) || !MediaClassifier.hasLetter(title)) {
            return null;
        }
        return new String[]{artist, title};
    }

    /**
     * Правило переноса в «Прочие»: одно или несколько условий через запятую,
     * точку с запятой или перевод строки. Условия ищутся как часть имени файла
     * без учёта регистра и диакритики. Специальные символы не являются
     * регулярным выражением, а цифры и знаки учитываются буквально.
     */
    public static boolean matchesMoveRule(String displayName, String pattern) {
        if (displayName == null || pattern == null) {
            return false;
        }
        String name = normalize(displayName);
        for (String term : moveRuleTerms(pattern)) {
            if (name.contains(normalize(term))) {
                return true;
            }
        }
        return false;
    }

    public static List<String> moveRuleTerms(String pattern) {
        List<String> terms = new ArrayList<>();
        if (pattern == null) {
            return terms;
        }
        for (String part : pattern.split("[,;\\r\\n]+")) {
            String term = part.trim();
            if (!term.isEmpty()) {
                terms.add(term);
            }
        }
        return terms;
    }

    private static String parentPath(String path) {
        File file = new File(path);
        File parent = file.getParentFile();
        return parent == null ? "" : parent.getAbsolutePath();
    }

    public static String normalize(String value) {
        if (value == null) {
            return "";
        }
        String lower = value.toLowerCase(Locale.ROOT).replace('ё', 'е');
        String decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD);
        return decomposed.replaceAll("\\p{M}+", "");
    }

    public static int groupOf(String value) {
        if (value == null || value.trim().isEmpty()) {
            return 0;
        }
        String trimmed = value.trim();
        char first = trimmed.charAt(0);
        if (!Character.isLetter(first)) {
            return 0;
        }
        Character.UnicodeScript script = Character.UnicodeScript.of(first);
        if (script == Character.UnicodeScript.LATIN) {
            return 1;
        }
        if (script == Character.UnicodeScript.CYRILLIC) {
            return 2;
        }
        return 0;
    }

    public static String extensionOfFile(String displayName) {
        return extensionOf(displayName);
    }
}
