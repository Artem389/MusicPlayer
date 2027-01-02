package com.artem389.musicplayer.data;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import androidx.documentfile.provider.DocumentFile;

import com.artem389.musicplayer.BuildConfig;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class BackupManager {
    public static final int EXPORT_MUSIC = 1;
    public static final int EXPORT_HIDDEN = 1 << 1;
    public static final int EXPORT_OTHER = 1 << 2;
    public static final int EXPORT_TEXTS = 1 << 3;
    public static final int EXPORT_SETTINGS = 1 << 4;
    public static final int EXPORT_ALL = EXPORT_MUSIC
            | EXPORT_HIDDEN
            | EXPORT_OTHER
            | EXPORT_TEXTS
            | EXPORT_SETTINGS;

    public interface Listener {
        void onProgress(String message, int current, int total);

        void onComplete(String message, List<String> failedFiles);

        void onError(String message);
    }

    private static final int BACKUP_VERSION = 1;
    private static final String BACKUP_DIR = "MusicPlayerBackup";

    private final Context context;
    private final ContentResolver resolver;
    private final TrackRepository trackRepository;
    private final SettingsRepository settingsRepository;
    private final TrackDao trackDao;
    private final PlaylistDao playlistDao;
    private final LyricsDao lyricsDao;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    public BackupManager(Context context) {
        this.context = context.getApplicationContext();
        resolver = this.context.getContentResolver();
        trackRepository = new TrackRepository(this.context);
        settingsRepository = new SettingsRepository(this.context);
        AppDatabase database = AppDatabase.getInstance(this.context);
        trackDao = database.trackDao();
        playlistDao = database.playlistDao();
        lyricsDao = database.lyricsDao();
    }

    public void exportBackup(Uri treeUri, Listener listener) {
        exportBackup(treeUri, EXPORT_ALL, listener);
    }

    public void exportBackup(Uri treeUri, int scope, Listener listener) {
        executor.execute(() -> {
            try {
                List<String> failedFiles = doExport(treeUri, scope, listener);
                mainHandler.post(() -> listener.onComplete("Экспорт завершён", failedFiles));
            } catch (Exception exception) {
                mainHandler.post(() -> listener.onError(message(exception)));
            }
        });
    }

    public void importBackup(Uri treeUri, Listener listener) {
        executor.execute(() -> {
            try {
                doImport(treeUri, listener);
                mainHandler.post(() -> listener.onComplete(
                        "Импорт завершён",
                        Collections.emptyList()
                ));
            } catch (Exception exception) {
                mainHandler.post(() -> listener.onError(message(exception)));
            }
        });
    }

    private List<String> doExport(Uri treeUri, int scope, Listener listener)
            throws IOException, JSONException {
        notifyProgress(listener, "Подготовка копии", 0, 1);
        DocumentFile tree = DocumentFile.fromTreeUri(context, treeUri);
        if (tree == null) {
            throw new IOException("Не удалось открыть выбранную папку");
        }

        DocumentFile oldBackup = tree.findFile(BACKUP_DIR);
        if (oldBackup != null) {
            oldBackup.delete();
        }
        DocumentFile backupRoot = tree.createDirectory(BACKUP_DIR);
        if (backupRoot == null) {
            throw new IOException("Не удалось создать папку " + BACKUP_DIR);
        }
        DocumentFile musicDir = backupRoot.createDirectory("music");
        DocumentFile lyricsDir = backupRoot.createDirectory("lyrics");
        if (musicDir == null || lyricsDir == null) {
            throw new IOException("Не удалось создать каталоги копии");
        }

        List<Track> allTracks = trackDao.getAllSync();
        List<Lyrics> allLyrics = lyricsDao.getAllSync();
        Set<Long> lyricTrackIds = new HashSet<>();
        for (Lyrics lyrics : allLyrics) {
            lyricTrackIds.add(lyrics.trackId);
        }

        boolean exportMusic = (scope & EXPORT_MUSIC) != 0;
        boolean exportHidden = (scope & EXPORT_HIDDEN) != 0;
        boolean exportOther = (scope & EXPORT_OTHER) != 0;
        boolean exportLyrics = (scope & EXPORT_TEXTS) != 0;
        boolean exportSettings = (scope & EXPORT_SETTINGS) != 0;

        Set<Long> audioTrackIds = new HashSet<>();
        Set<Long> plannedTrackIds = new HashSet<>();
        for (Track track : allTracks) {
            if (track.missing || track.ignored) {
                continue;
            }
            boolean audioSelected = (exportMusic && track.category == Track.CATEGORY_MUSIC)
                    || (exportHidden && track.category == Track.CATEGORY_HIDDEN)
                    || (exportOther && track.category == Track.CATEGORY_OTHER);
            if (audioSelected) {
                audioTrackIds.add(track.id);
                plannedTrackIds.add(track.id);
            }
            if (exportLyrics && lyricTrackIds.contains(track.id)) {
                plannedTrackIds.add(track.id);
            }
            if (exportSettings) {
                plannedTrackIds.add(track.id);
            }
        }

        List<Track> tracks = new ArrayList<>();
        for (Track track : allTracks) {
            if (plannedTrackIds.contains(track.id)) {
                tracks.add(track);
            }
        }

        Map<Long, String> backupPathByTrackId = new HashMap<>();
        Set<String> usedNames = new HashSet<>();
        List<String> failedFiles = new ArrayList<>();
        JSONArray tracksJson = new JSONArray();
        int total = tracks.size() + (exportLyrics ? 1 : 0) + 3;
        int progress = 0;

        for (Track track : tracks) {
            String fileName = uniqueFileName(track.displayName, track.id, usedNames);
            String backupPath = "music/" + fileName;
            backupPathByTrackId.put(track.id, backupPath);
            boolean hasAudio = false;
            if (audioTrackIds.contains(track.id)) {
                DocumentFile target = null;
                try {
                    String mimeType = mimeTypeFor(track.mimeType, fileName);
                    target = musicDir.createFile(mimeType, fileName);
                    if (target == null) {
                        throw new IOException("Не удалось создать файл " + fileName);
                    }
                    copyContentToDocument(Uri.parse(track.contentUri), target);
                    hasAudio = true;
                } catch (Exception exception) {
                    if (target != null) {
                        try {
                            target.delete();
                        } catch (RuntimeException ignoredException) {
                            // The partial file is not part of the backup either way.
                        }
                    }
                    failedFiles.add(displayName(track) + ": " + message(exception));
                }
            }
            if (exportSettings) {
                tracksJson.put(trackJson(track, backupPath, hasAudio));
            }

            progress++;
            notifyProgress(
                    listener,
                    hasAudio ? "Копирование музыки" : "Сохранение списка",
                    progress,
                    total
            );
        }

        JSONArray playlistsJson = new JSONArray();
        for (Playlist playlist : playlistDao.getAllSync()) {
            JSONArray refs = new JSONArray();
            for (PlaylistTrack playlistTrack : playlistDao.getTracksForPlaylistSync(playlist.id)) {
                String backupPath = backupPathByTrackId.get(playlistTrack.trackId);
                if (backupPath != null) {
                    refs.put(backupPath);
                }
            }
            JSONObject item = new JSONObject();
            item.put("name", playlist.name);
            item.put("createdAt", playlist.createdAt);
            item.put("updatedAt", playlist.updatedAt);
            item.put("tracks", refs);
            playlistsJson.put(item);
        }

        JSONObject settings = new JSONObject();
        JSONArray ignored = new JSONArray();
        for (String extension : settingsRepository.getIgnoredExtensions()) {
            ignored.put(extension);
        }
        settings.put("ignoredExtensions", ignored);
        settings.put("moveToOtherPattern", settingsRepository.getMoveToOtherPattern());
        settings.put("notificationTimeoutMinutes",
                settingsRepository.getNotificationTimeoutMinutes());

        JSONArray lyricsJson = new JSONArray();
        if (exportLyrics) {
            Set<String> usedLyricNames = new HashSet<>();
            for (Lyrics lyrics : allLyrics) {
                String backupPath = backupPathByTrackId.get(lyrics.trackId);
                if (backupPath == null) {
                    continue;
                }
                if (exportSettings) {
                    JSONObject item = new JSONObject();
                    item.put("backupPath", backupPath);
                    item.put("source", lyrics.source);
                    item.put("plainText", lyrics.plainText);
                    item.put("syncedText", lyrics.syncedText);
                    item.put("lrclibId", lyrics.lrclibId);
                    item.put("updatedAt", lyrics.updatedAt);
                    lyricsJson.put(item);
                }

                String text = lyrics.syncedText != null && !lyrics.syncedText.trim().isEmpty()
                        ? lyrics.syncedText
                        : lyrics.plainText;
                if (text == null || text.trim().isEmpty()) {
                    continue;
                }
                String base = backupPath.substring("music/".length());
                int dot = base.lastIndexOf('.');
                if (dot > 0) {
                    base = base.substring(0, dot);
                }
                String name = uniqueFileName(base + ".lrc", lyrics.trackId, usedLyricNames);
                try {
                    writeText(lyricsDir, name, "text/x-lrc", text);
                } catch (Exception exception) {
                    failedFiles.add("lyrics/" + name + ": " + message(exception));
                }
            }
            progress++;
            notifyProgress(listener, "Копирование текстов", progress, total);
        }

        if (exportSettings) {
            JSONObject root = new JSONObject();
            root.put("version", BACKUP_VERSION);
            root.put("appVersion", BuildConfig.VERSION_NAME);
            root.put("createdAt", System.currentTimeMillis());
            root.put("settings", settings);
            root.put("tracks", tracksJson);
            root.put("playlists", playlistsJson);
            root.put("lyrics", lyricsJson);

            writeText(backupRoot, "backup.json", "application/json", root.toString(2));
            writeText(
                    backupRoot,
                    "README.txt",
                    "text/plain",
                    "Резервная копия MusicPlayer.\n\n"
                            + "music/ — аудиофайлы.\n"
                            + "lyrics/ — тексты, если они уже сохранены.\n"
                            + "backup.json — настройки, избранное, категории, плейлисты "
                            + "и история прослушиваний.\n\n"
                            + "Импорт: MusicPlayer -> Настройки -> Импорт из копии, "
                            + "затем выбрать эту папку.\n"
            );
        }
        writeText(backupRoot, ".nomedia", "application/octet-stream", "");
        progress = total;
        notifyProgress(listener, "Готово", progress, total);
        return failedFiles;
    }

    private void doImport(Uri treeUri, Listener listener) throws IOException, JSONException {
        notifyProgress(listener, "Чтение копии", 0, 1);
        DocumentFile root = DocumentFile.fromTreeUri(context, treeUri);
        if (root == null) {
            throw new IOException("Не удалось открыть выбранную папку");
        }
        if (root.findFile("backup.json") == null) {
            DocumentFile nested = root.findFile(BACKUP_DIR);
            if (nested != null && nested.findFile("backup.json") != null) {
                root = nested;
            }
        }
        DocumentFile backupJsonFile = root.findFile("backup.json");
        if (backupJsonFile == null) {
            throw new IOException("В выбранной папке нет backup.json");
        }
        JSONObject rootJson = new JSONObject(readText(backupJsonFile));
        int version = rootJson.optInt("version", 0);
        if (version != BACKUP_VERSION) {
            throw new IOException("Неподдерживаемая версия копии: " + version);
        }

        JSONObject settingsJson = rootJson.optJSONObject("settings");
        if (settingsJson != null) {
            JSONArray ignored = settingsJson.optJSONArray("ignoredExtensions");
            if (ignored != null) {
                StringBuilder csv = new StringBuilder();
                for (int i = 0; i < ignored.length(); i++) {
                    if (i > 0) {
                        csv.append(", ");
                    }
                    csv.append(ignored.optString(i));
                }
                settingsRepository.setIgnoredExtensions(csv.toString());
            }
            if (settingsJson.has("moveToOtherPattern")) {
                settingsRepository.setMoveToOtherPattern(
                        settingsJson.optString("moveToOtherPattern", "")
                );
            }
            settingsRepository.setNotificationTimeoutMinutes(
                    settingsJson.optInt("notificationTimeoutMinutes", 0)
            );
        }

        DocumentFile musicDir = root.findFile("music");
        JSONArray tracksJson = rootJson.optJSONArray("tracks");
        if (musicDir == null || tracksJson == null) {
            throw new IOException("В копии нет папки music или списка треков");
        }

        List<Track> existingTracks = trackRepository.scanNow();
        if (existingTracks == null) {
            throw new IOException("Не удалось прочитать текущую библиотеку");
        }
        Map<String, Track> existingByFingerprint = new HashMap<>();
        for (Track track : existingTracks) {
            if (track.missing || track.ignored) {
                continue;
            }
            String trackFingerprint = fingerprint(track.displayName, track.size);
            if (!existingByFingerprint.containsKey(trackFingerprint)) {
                existingByFingerprint.put(trackFingerprint, track);
            }
        }

        Map<String, Long> mediaIdByBackupPath = new HashMap<>();
        Map<String, Long> existingIdByBackupPath = new HashMap<>();
        int total = tracksJson.length() + 3;
        int progress = 0;
        for (int i = 0; i < tracksJson.length(); i++) {
            JSONObject item = tracksJson.optJSONObject(i);
            if (item == null) {
                continue;
            }
            String backupPath = item.optString("backupPath");
            String displayName = item.optString("displayName", backupPath);
            Track existing = existingByFingerprint.get(
                    fingerprint(displayName, item.optLong("size", 0L))
            );
            if (existing != null) {
                existingIdByBackupPath.put(backupPath, existing.id);
                progress++;
                notifyProgress(listener, "Проверка уже импортированных треков", progress, total);
                continue;
            }
            if (!item.optBoolean("hasAudio", true)) {
                progress++;
                notifyProgress(listener, "Проверка текстов без музыки", progress, total);
                continue;
            }
            String fileName = backupPath.startsWith("music/")
                    ? backupPath.substring("music/".length())
                    : backupPath;
            DocumentFile source = musicDir.findFile(fileName);
            if (source == null) {
                throw new IOException("В копии нет файла " + fileName);
            }
            long mediaId = insertIntoMediaStore(source, item, fileName);
            mediaIdByBackupPath.put(backupPath, mediaId);
            progress++;
            notifyProgress(listener, "Копирование музыки в библиотеку", progress, total);
        }

        notifyProgress(listener, "Обновление библиотеки", progress, total);
        List<Track> tracks = trackRepository.scanNow();
        if (tracks == null) {
            throw new IOException("Не удалось обновить библиотеку");
        }
        Map<Long, Track> trackByMediaId = new HashMap<>();
        Map<Long, Track> trackById = new HashMap<>();
        for (Track track : tracks) {
            trackByMediaId.put(track.mediaId, track);
            trackById.put(track.id, track);
        }

        Map<String, Track> importedTracks = new HashMap<>();
        JSONArray importedArray = rootJson.optJSONArray("tracks");
        if (importedArray != null) {
            for (int i = 0; i < importedArray.length(); i++) {
                JSONObject item = importedArray.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String backupPath = item.optString("backupPath");
                Track track = null;
                Long existingId = existingIdByBackupPath.get(backupPath);
                if (existingId != null) {
                    track = trackById.get(existingId);
                } else {
                    Long mediaId = mediaIdByBackupPath.get(backupPath);
                    if (mediaId != null) {
                        track = trackByMediaId.get(mediaId);
                    }
                }
                if (track == null) {
                    continue;
                }
                track.favorite = item.optBoolean("favorite", false);
                track.category = item.optInt("category", Track.CATEGORY_MUSIC);
                track.categoryManual = item.optBoolean("categoryManual", false);
                track.playCount = item.optInt("playCount", track.playCount);
                track.skipCount = item.optInt("skipCount", track.skipCount);
                track.lastPlayedAt = item.optLong("lastPlayedAt", track.lastPlayedAt);
                track.lastSkippedAt = item.optLong("lastSkippedAt", track.lastSkippedAt);
                track.heardCount = item.optInt("heardCount", track.heardCount);
                track.lastHeardAt = item.optLong("lastHeardAt", track.lastHeardAt);
                track.waveExcluded = item.optBoolean("waveExcluded", track.waveExcluded);
                trackDao.update(track);
                importedTracks.put(backupPath, track);
            }
        }

        JSONArray playlistsJson = rootJson.optJSONArray("playlists");
        if (playlistsJson != null) {
            for (int i = 0; i < playlistsJson.length(); i++) {
                JSONObject item = playlistsJson.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String name = item.optString("name", "Плейлист");
                Playlist playlist = playlistDao.getByNameSync(name);
                if (playlist == null) {
                    playlist = new Playlist();
                    playlist.name = name;
                    playlist.createdAt = item.optLong("createdAt", System.currentTimeMillis());
                    playlist.updatedAt = item.optLong("updatedAt", System.currentTimeMillis());
                    playlist.id = playlistDao.insert(playlist);
                }
                JSONArray refs = item.optJSONArray("tracks");
                if (refs == null) {
                    continue;
                }
                int position = 0;
                for (int j = 0; j < refs.length(); j++) {
                    Track track = importedTracks.get(refs.optString(j));
                    if (track == null) {
                        continue;
                    }
                    PlaylistTrack playlistTrack = new PlaylistTrack();
                    playlistTrack.playlistId = playlist.id;
                    playlistTrack.trackId = track.id;
                    playlistTrack.position = position++;
                    playlistTrack.addedAt = System.currentTimeMillis();
                    playlistDao.insertTrack(playlistTrack);
                }
                playlistDao.touch(playlist.id, System.currentTimeMillis());
            }
        }

        JSONArray lyricsJson = rootJson.optJSONArray("lyrics");
        if (lyricsJson != null) {
            for (int i = 0; i < lyricsJson.length(); i++) {
                JSONObject item = lyricsJson.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                Track track = importedTracks.get(item.optString("backupPath"));
                if (track == null) {
                    continue;
                }
                Lyrics lyrics = new Lyrics();
                lyrics.trackId = track.id;
                lyrics.source = item.optString("source", "lrclib");
                lyrics.plainText = item.optString("plainText", "");
                lyrics.syncedText = item.optString("syncedText", "");
                lyrics.lrclibId = item.optLong("lrclibId", 0L);
                lyrics.updatedAt = item.optLong("updatedAt", System.currentTimeMillis());
                lyricsDao.upsert(lyrics);
            }
        }
        progress = total;
        notifyProgress(listener, "Готово", progress, total);
    }

    private void notifyProgress(Listener listener, String message, int current, int total) {
        mainHandler.post(() -> listener.onProgress(message, current, total));
    }

    private long insertIntoMediaStore(
            DocumentFile source,
            JSONObject item,
            String fallbackName
    ) throws IOException {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            throw new IOException("Импорт музыки поддерживается на Android 10 и новее");
        }
        String displayName = item.optString("displayName", fallbackName);
        String mimeType = mimeTypeFor(item.optString("mimeType"), displayName);
        ContentValues values = new ContentValues();
        values.put(MediaStore.Audio.Media.DISPLAY_NAME, displayName);
        values.put(MediaStore.Audio.Media.MIME_TYPE, mimeType);
        values.put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/");
        values.put(MediaStore.Audio.Media.IS_PENDING, 1);

        Uri targetUri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values);
        if (targetUri == null) {
            throw new IOException("Не удалось создать файл " + displayName);
        }

        try (InputStream in = resolver.openInputStream(source.getUri());
             OutputStream out = resolver.openOutputStream(targetUri)) {
            if (in == null || out == null) {
                throw new IOException("Не удалось открыть поток для " + displayName);
            }
            copy(in, out);
        } catch (IOException exception) {
            resolver.delete(targetUri, null, null);
            throw exception;
        }

        ContentValues ready = new ContentValues();
        ready.put(MediaStore.Audio.Media.IS_PENDING, 0);
        resolver.update(targetUri, ready, null, null);
        return ContentUris.parseId(targetUri);
    }

    private void copyContentToDocument(Uri sourceUri, DocumentFile target)
            throws IOException {
        try (InputStream in = resolver.openInputStream(sourceUri);
             OutputStream out = resolver.openOutputStream(target.getUri())) {
            if (in == null || out == null) {
                throw new IOException("Не удалось открыть поток для " + target.getName());
            }
            copy(in, out);
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[16 * 1024];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        out.flush();
    }

    private void writeText(
            DocumentFile parent,
            String name,
            String mimeType,
            String text
    ) throws IOException {
        DocumentFile existing = parent.findFile(name);
        if (existing != null) {
            existing.delete();
        }
        DocumentFile target = parent.createFile(mimeType, name);
        if (target == null) {
            throw new IOException("Не удалось создать " + name);
        }
        try (OutputStream out = resolver.openOutputStream(target.getUri())) {
            if (out == null) {
                throw new IOException("Не удалось записать " + name);
            }
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }

    private String readText(DocumentFile file) throws IOException {
        try (InputStream in = resolver.openInputStream(file.getUri());
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (in == null) {
                throw new IOException("Не удалось прочитать " + file.getName());
            }
            copy(in, out);
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static JSONObject trackJson(Track track, String backupPath, boolean hasAudio)
            throws JSONException {
        JSONObject item = new JSONObject();
        item.put("backupPath", backupPath);
        item.put("displayName", track.displayName);
        item.put("mimeType", track.mimeType);
        item.put("title", track.title);
        item.put("artist", track.artist);
        item.put("album", track.album);
        item.put("favorite", track.favorite);
        item.put("category", track.category);
        item.put("categoryManual", track.categoryManual);
        item.put("duration", track.duration);
        item.put("dateAdded", track.dateAdded);
        item.put("dateModified", track.dateModified);
        item.put("size", track.size);
        item.put("playCount", track.playCount);
        item.put("skipCount", track.skipCount);
        item.put("lastPlayedAt", track.lastPlayedAt);
        item.put("lastSkippedAt", track.lastSkippedAt);
        item.put("heardCount", track.heardCount);
        item.put("lastHeardAt", track.lastHeardAt);
        item.put("waveExcluded", track.waveExcluded);
        item.put("hasAudio", hasAudio);
        return item;
    }

    private static String displayName(Track track) {
        if (track.displayName != null && !track.displayName.trim().isEmpty()) {
            return track.displayName;
        }
        if (track.title != null && !track.title.trim().isEmpty()) {
            return track.title;
        }
        return "track-" + track.id;
    }

    private static String uniqueFileName(String displayName, long trackId, Set<String> used) {
        String name = displayName == null ? "" : displayName.trim();
        if (name.isEmpty()) {
            name = "track-" + trackId;
        }
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        String base = name;
        String extension = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            extension = name.substring(dot);
        }
        String candidate = base + extension;
        int counter = 1;
        while (!used.add(candidate.toLowerCase(Locale.ROOT))) {
            candidate = base + " (" + counter + ")" + extension;
            counter++;
        }
        return candidate;
    }

    private static String fingerprint(String displayName, long size) {
        return (displayName == null ? "" : displayName.toLowerCase(Locale.ROOT)) + "|" + size;
    }

    private static String mimeTypeFor(String declared, String fileName) {
        if (declared != null && !declared.trim().isEmpty() && declared.contains("/")) {
            return declared;
        }
        int dot = fileName.lastIndexOf('.');
        if (dot >= 0 && dot < fileName.length() - 1) {
            String extension = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
            String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
            if (mime != null) {
                return mime;
            }
        }
        return "audio/mpeg";
    }

    private static String message(Exception exception) {
        String text = exception.getMessage();
        return text == null || text.trim().isEmpty()
                ? "Ошибка резервной копии"
                : text;
    }
}
