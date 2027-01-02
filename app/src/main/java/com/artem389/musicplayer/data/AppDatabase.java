package com.artem389.musicplayer.data;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

@Database(
        entities = {Track.class, TrackFts.class, Playlist.class, PlaylistTrack.class, Lyrics.class},
        version = 7,
        exportSchema = false
)
public abstract class AppDatabase extends RoomDatabase {
    private static volatile AppDatabase instance;

    private static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE tracks ADD COLUMN searchText TEXT");
        }
    };

    private static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS playlists (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "name TEXT NOT NULL, " +
                    "createdAt INTEGER NOT NULL, " +
                    "updatedAt INTEGER NOT NULL)");
            database.execSQL("CREATE TABLE IF NOT EXISTS playlist_tracks (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "playlistId INTEGER NOT NULL, " +
                    "trackId INTEGER NOT NULL, " +
                    "position INTEGER NOT NULL, " +
                    "addedAt INTEGER NOT NULL, " +
                    "FOREIGN KEY(playlistId) REFERENCES playlists(id) ON UPDATE NO ACTION ON DELETE CASCADE, " +
                    "FOREIGN KEY(trackId) REFERENCES tracks(id) ON UPDATE NO ACTION ON DELETE CASCADE)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_playlist_tracks_playlistId " +
                    "ON playlist_tracks (playlistId)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_playlist_tracks_trackId " +
                    "ON playlist_tracks (trackId)");
            database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_playlist_tracks_playlistId_trackId " +
                    "ON playlist_tracks (playlistId, trackId)");
        }
    };

    private static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS lyrics (" +
                    "trackId INTEGER PRIMARY KEY NOT NULL, " +
                    "source TEXT, " +
                    "plainText TEXT, " +
                    "syncedText TEXT, " +
                    "lrclibId INTEGER NOT NULL, " +
                    "updatedAt INTEGER NOT NULL, " +
                    "FOREIGN KEY(trackId) REFERENCES tracks(id) ON UPDATE NO ACTION ON DELETE CASCADE)");
        }
    };

    private static final Migration MIGRATION_4_5 = new Migration(4, 5) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE tracks ADD COLUMN genre TEXT");
            database.execSQL("ALTER TABLE tracks ADD COLUMN playCount INTEGER NOT NULL DEFAULT 0");
            database.execSQL("ALTER TABLE tracks ADD COLUMN skipCount INTEGER NOT NULL DEFAULT 0");
            database.execSQL("ALTER TABLE tracks ADD COLUMN lastPlayedAt INTEGER NOT NULL DEFAULT 0");
            database.execSQL("ALTER TABLE tracks ADD COLUMN lastSkippedAt INTEGER NOT NULL DEFAULT 0");
        }
    };

    private static final Migration MIGRATION_5_6 = new Migration(5, 6) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS `tracks_fts` " +
                    "USING FTS4(`searchText` TEXT, tokenize=unicode61, content=`tracks`)");
            database.execSQL("CREATE TRIGGER IF NOT EXISTS " +
                    "room_fts_content_sync_tracks_fts_BEFORE_UPDATE " +
                    "BEFORE UPDATE ON `tracks` BEGIN " +
                    "DELETE FROM `tracks_fts` WHERE `docid`=OLD.`rowid`; END");
            database.execSQL("CREATE TRIGGER IF NOT EXISTS " +
                    "room_fts_content_sync_tracks_fts_BEFORE_DELETE " +
                    "BEFORE DELETE ON `tracks` BEGIN " +
                    "DELETE FROM `tracks_fts` WHERE `docid`=OLD.`rowid`; END");
            database.execSQL("CREATE TRIGGER IF NOT EXISTS " +
                    "room_fts_content_sync_tracks_fts_AFTER_UPDATE " +
                    "AFTER UPDATE ON `tracks` BEGIN " +
                    "INSERT INTO `tracks_fts`(`docid`, `searchText`) " +
                    "VALUES (NEW.`rowid`, NEW.`searchText`); END");
            database.execSQL("CREATE TRIGGER IF NOT EXISTS " +
                    "room_fts_content_sync_tracks_fts_AFTER_INSERT " +
                    "AFTER INSERT ON `tracks` BEGIN " +
                    "INSERT INTO `tracks_fts`(`docid`, `searchText`) " +
                    "VALUES (NEW.`rowid`, NEW.`searchText`); END");
            database.execSQL("INSERT INTO `tracks_fts`(`docid`, `searchText`) " +
                    "SELECT `id`, `searchText` FROM `tracks`");
        }
    };

    private static final Migration MIGRATION_6_7 = new Migration(6, 7) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE tracks ADD COLUMN heardCount INTEGER NOT NULL DEFAULT 0");
            database.execSQL("ALTER TABLE tracks ADD COLUMN lastHeardAt INTEGER NOT NULL DEFAULT 0");
            database.execSQL("ALTER TABLE tracks ADD COLUMN waveExcluded INTEGER NOT NULL DEFAULT 0");
        }
    };

    public abstract TrackDao trackDao();

    public abstract PlaylistDao playlistDao();

    public abstract LyricsDao lyricsDao();

    public static AppDatabase getInstance(Context context) {
        if (instance == null) {
            synchronized (AppDatabase.class) {
                if (instance == null) {
                    instance = Room.databaseBuilder(
                                    context.getApplicationContext(),
                                    AppDatabase.class,
                                    "music.db"
                            )
                            .addMigrations(
                                    MIGRATION_1_2,
                                    MIGRATION_2_3,
                                    MIGRATION_3_4,
                                    MIGRATION_4_5,
                                    MIGRATION_5_6,
                                    MIGRATION_6_7
                            )
                            .build();
                }
            }
        }
        return instance;
    }
}
