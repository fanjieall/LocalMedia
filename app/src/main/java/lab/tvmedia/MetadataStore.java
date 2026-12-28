package lab.tvmedia;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class MetadataStore {
    public static final class ScanItem {
        public final String key;
        public final String scope;
        public final String location;
        public final String name;
        public final String kind;
        public final String mime;
        public final Long modifiedMillis;
        public final Long durationMillis;

        public ScanItem(String key, String scope, String location, String name, String kind, String mime,
                        Long modifiedMillis, Long durationMillis) {
            this.key = key;
            this.scope = scope;
            this.location = location;
            this.name = name;
            this.kind = kind;
            this.mime = mime;
            this.modifiedMillis = modifiedMillis;
            this.durationMillis = durationMillis;
        }
    }

    public static final class MediaItem {
        public final String key;
        public final String location;
        public final String name;
        public final MediaEntry.Kind kind;
        public final Long modifiedMillis;
        public final Long durationMillis;
        public final boolean present;

        MediaItem(String key, String location, String name, String kind, Long modifiedMillis, Long durationMillis) {
            this(key, location, name, kind, modifiedMillis, durationMillis, true);
        }

        MediaItem(String key, String location, String name, String kind, Long modifiedMillis, Long durationMillis,
                  boolean present) {
            this.key = key;
            this.location = location;
            this.name = name;
            MediaEntry.Kind parsed;
            try {
                parsed = MediaEntry.Kind.valueOf(kind);
            } catch (IllegalArgumentException | NullPointerException invalid) {
                parsed = MediaEntry.Kind.IMAGE;
            }
            this.kind = parsed;
            this.modifiedMillis = modifiedMillis;
            this.durationMillis = durationMillis;
            this.present = present;
        }

        public MediaEntry toEntry() {
            return new MediaEntry(location, name, kind, modifiedMillis, durationMillis);
        }
    }

    public static final class Position {
        public final long positionMillis;
        public final long durationMillis;

        Position(long positionMillis, long durationMillis) {
            this.positionMillis = positionMillis;
            this.durationMillis = durationMillis;
        }
    }

    public static final class TitleOverride {
        public final String customTitle;
        public final String tags;

        TitleOverride(String customTitle, String tags) {
            this.customTitle = customTitle;
            this.tags = tags;
        }
    }

    private static final class OpenHelper extends SQLiteOpenHelper {
        OpenHelper(Context context) {
            super(context, "media_meta.db", null, 1);
        }

        @Override public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE media_items(key TEXT PRIMARY KEY, scope TEXT NOT NULL, location TEXT NOT NULL,"
                    + " name TEXT NOT NULL, kind TEXT NOT NULL, mime TEXT, modified_ms INTEGER, duration_ms INTEGER,"
                    + " last_seen_ms INTEGER NOT NULL)");
            db.execSQL("CREATE INDEX media_items_scope ON media_items(scope)");
            db.execSQL("CREATE INDEX media_items_name ON media_items(name)");
            db.execSQL("CREATE TABLE favorites(key TEXT PRIMARY KEY, location TEXT NOT NULL, name TEXT NOT NULL,"
                    + " kind TEXT NOT NULL, added_ms INTEGER NOT NULL)");
            db.execSQL("CREATE TABLE playback_positions(key TEXT PRIMARY KEY, position_ms INTEGER NOT NULL,"
                    + " duration_ms INTEGER, updated_ms INTEGER NOT NULL)");
            db.execSQL("CREATE TABLE overrides(key TEXT PRIMARY KEY, custom_title TEXT, tags TEXT)");
            db.execSQL("CREATE TABLE scan_state(scope TEXT PRIMARY KEY, last_scan_ms INTEGER NOT NULL)");
        }

        @Override public void onUpgrade(SQLiteDatabase db, int from, int to) {
            db.execSQL("DROP TABLE IF EXISTS media_items");
            db.execSQL("DROP TABLE IF EXISTS favorites");
            db.execSQL("DROP TABLE IF EXISTS playback_positions");
            db.execSQL("DROP TABLE IF EXISTS overrides");
            db.execSQL("DROP TABLE IF EXISTS scan_state");
            onCreate(db);
        }
    }

    private final OpenHelper helper;

    public MetadataStore(Context context) {
        helper = new OpenHelper(context);
    }

    /** Replaces the snapshot for one scope; returns keys that vanished from the scope. */
    public synchronized List<String> replaceScan(String scope, List<ScanItem> items, long runId) {
        SQLiteDatabase db = helper.getWritableDatabase();
        List<String> removed = new ArrayList<>();
        db.beginTransaction();
        try {
            Set<String> seen = new HashSet<>();
            for (ScanItem item : items) {
                seen.add(item.key);
                ContentValues values = new ContentValues();
                values.put("key", item.key);
                values.put("scope", scope);
                values.put("location", item.location);
                values.put("name", item.name);
                values.put("kind", item.kind);
                values.put("mime", item.mime);
                values.put("modified_ms", item.modifiedMillis);
                values.put("duration_ms", item.durationMillis);
                values.put("last_seen_ms", runId);
                db.insertWithOnConflict("media_items", null, values, SQLiteDatabase.CONFLICT_REPLACE);
            }
            try (Cursor cursor = db.query("media_items", new String[]{"key"},
                    "scope=? AND last_seen_ms!=?", new String[]{scope, Long.toString(runId)}, null, null, null)) {
                while (cursor != null && cursor.moveToNext()) removed.add(cursor.getString(0));
            }
            db.delete("media_items", "scope=? AND last_seen_ms!=?",
                    new String[]{scope, Long.toString(runId)});
            db.execSQL("INSERT OR REPLACE INTO scan_state(scope, last_scan_ms) VALUES(?,?)",
                    new Object[]{scope, runId});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return removed;
    }

    public synchronized List<MediaItem> search(String query, int limit) {
        String pattern = MetadataRules.searchPattern(query);
        if (pattern == null) return new ArrayList<>();
        List<MediaItem> result = new ArrayList<>();
        try (Cursor cursor = helper.getReadableDatabase().query("media_items",
                new String[]{"key", "location", "name", "kind", "modified_ms", "duration_ms"},
                "name LIKE ? ESCAPE '" + MetadataRules.LIKE_ESCAPE + "'", new String[]{pattern},
                null, null, "modified_ms DESC", Integer.toString(limit))) {
            readItems(cursor, result);
        } catch (RuntimeException failure) {
            // an unavailable database simply yields no results
        }
        return result;
    }

    public synchronized boolean isFavorite(String key) {
        if (key == null) return false;
        try (Cursor cursor = helper.getReadableDatabase().query("favorites", new String[]{"key"},
                "key=?", new String[]{key}, null, null, null)) {
            return cursor != null && cursor.moveToFirst();
        } catch (RuntimeException failure) {
            return false;
        }
    }

    /** Returns the new favorite state. */
    public synchronized boolean toggleFavorite(String key, MediaEntry entry) {
        if (key == null) return false;
        SQLiteDatabase db = helper.getWritableDatabase();
        if (isFavorite(key)) {
            db.delete("favorites", "key=?", new String[]{key});
            return false;
        }
        ContentValues values = new ContentValues();
        values.put("key", key);
        values.put("location", entry.location);
        values.put("name", entry.name);
        values.put("kind", entry.kind.name());
        values.put("added_ms", System.currentTimeMillis());
        db.insertWithOnConflict("favorites", null, values, SQLiteDatabase.CONFLICT_REPLACE);
        return true;
    }

    public synchronized Set<String> favoriteKeys() {
        Set<String> result = new HashSet<>();
        try (Cursor cursor = helper.getReadableDatabase().query("favorites", new String[]{"key"}, null, null, null, null, null)) {
            while (cursor != null && cursor.moveToNext()) result.add(cursor.getString(0));
        } catch (RuntimeException failure) {
            // ignore
        }
        return result;
    }

    public synchronized List<MediaItem> favoriteItems() {
        SQLiteDatabase db = helper.getReadableDatabase();
        List<MediaItem> result = new ArrayList<>();
        try (Cursor cursor = db.rawQuery("SELECT favorites.key, favorites.location, favorites.name, favorites.kind,"
                + " media_items.modified_ms, media_items.duration_ms,"
                + " CASE WHEN media_items.key IS NULL THEN 0 ELSE 1 END FROM favorites"
                + " LEFT JOIN media_items ON media_items.key = favorites.key"
                + " ORDER BY favorites.added_ms DESC", null)) {
            readItems(cursor, result);
        } catch (RuntimeException failure) {
            // ignore
        }
        return result;
    }

    public synchronized void savePosition(String key, long positionMillis, long durationMillis) {
        if (key == null || positionMillis <= 0) return;
        ContentValues values = new ContentValues();
        values.put("key", key);
        values.put("position_ms", positionMillis);
        values.put("duration_ms", durationMillis > 0 ? durationMillis : null);
        values.put("updated_ms", System.currentTimeMillis());
        helper.getWritableDatabase().insertWithOnConflict("playback_positions", null, values,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized Position position(String key) {
        if (key == null) return null;
        try (Cursor cursor = helper.getReadableDatabase().query("playback_positions",
                new String[]{"position_ms", "duration_ms"}, "key=?", new String[]{key}, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) return null;
            long position = cursor.getLong(0);
            long duration = cursor.isNull(1) ? 0 : cursor.getLong(1);
            return new Position(position, duration);
        } catch (RuntimeException failure) {
            return null;
        }
    }

    public synchronized void clearPosition(String key) {
        if (key == null) return;
        try {
            helper.getWritableDatabase().delete("playback_positions", "key=?", new String[]{key});
        } catch (RuntimeException failure) {
            // ignore
        }
    }

    public synchronized TitleOverride override(String key) {
        if (key == null) return null;
        try (Cursor cursor = helper.getReadableDatabase().query("overrides",
                new String[]{"custom_title", "tags"}, "key=?", new String[]{key}, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) return null;
            return new TitleOverride(cursor.isNull(0) ? null : cursor.getString(0),
                    cursor.isNull(1) ? null : cursor.getString(1));
        } catch (RuntimeException failure) {
            return null;
        }
    }

    public synchronized void setOverride(String key, String customTitle, String tags) {
        if (key == null) return;
        boolean blank = (customTitle == null || customTitle.trim().isEmpty())
                && (tags == null || tags.trim().isEmpty());
        SQLiteDatabase db = helper.getWritableDatabase();
        if (blank) {
            db.delete("overrides", "key=?", new String[]{key});
            return;
        }
        ContentValues values = new ContentValues();
        values.put("key", key);
        values.put("custom_title", customTitle == null || customTitle.trim().isEmpty() ? null : customTitle.trim());
        values.put("tags", tags == null || tags.trim().isEmpty() ? null : tags.trim());
        db.insertWithOnConflict("overrides", null, values, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized Map<String, TitleOverride> allOverrides() {
        Map<String, TitleOverride> result = new HashMap<>();
        try (Cursor cursor = helper.getReadableDatabase().query("overrides",
                new String[]{"key", "custom_title", "tags"}, null, null, null, null, null)) {
            while (cursor != null && cursor.moveToNext()) {
                result.put(cursor.getString(0), new TitleOverride(
                        cursor.isNull(1) ? null : cursor.getString(1),
                        cursor.isNull(2) ? null : cursor.getString(2)));
            }
        } catch (RuntimeException failure) {
            // ignore
        }
        return result;
    }

    public synchronized String displayTitle(String key, String fallback) {
        TitleOverride found = override(key);
        if (found != null && found.customTitle != null && !found.customTitle.isEmpty()) return found.customTitle;
        return fallback;
    }

    /** Full cleanup after a real file delete. */
    public synchronized void removeItem(String key) {
        if (key == null) return;
        SQLiteDatabase db = helper.getWritableDatabase();
        db.delete("media_items", "key=?", new String[]{key});
        db.delete("favorites", "key=?", new String[]{key});
        db.delete("playback_positions", "key=?", new String[]{key});
        db.delete("overrides", "key=?", new String[]{key});
    }

    /** Migrate metadata after an SAF rename or move produced a new document id. */
    public synchronized void migrateKey(String oldKey, String newKey) {
        if (oldKey == null || newKey == null || oldKey.equals(newKey)) return;
        SQLiteDatabase db = helper.getWritableDatabase();
        db.execSQL("UPDATE OR IGNORE media_items SET key=? WHERE key=?", new Object[]{newKey, oldKey});
        db.execSQL("DELETE FROM media_items WHERE key=?", new Object[]{oldKey});
        db.execSQL("UPDATE OR IGNORE favorites SET key=? WHERE key=?", new Object[]{newKey, oldKey});
        db.execSQL("DELETE FROM favorites WHERE key=?", new Object[]{oldKey});
        db.execSQL("UPDATE OR IGNORE playback_positions SET key=? WHERE key=?", new Object[]{newKey, oldKey});
        db.execSQL("DELETE FROM playback_positions WHERE key=?", new Object[]{oldKey});
        db.execSQL("UPDATE OR IGNORE overrides SET key=? WHERE key=?", new Object[]{newKey, oldKey});
        db.execSQL("DELETE FROM overrides WHERE key=?", new Object[]{oldKey});
    }

    public synchronized long lastScanMs(String scope) {
        try (Cursor cursor = helper.getReadableDatabase().query("scan_state",
                new String[]{"last_scan_ms"}, "scope=?", new String[]{scope}, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) return 0;
            return cursor.getLong(0);
        } catch (RuntimeException failure) {
            return 0;
        }
    }

    public synchronized void close() {
        helper.close();
    }

    private void readItems(Cursor cursor, List<MediaItem> out) {
        while (cursor != null && cursor.moveToNext()) {
            boolean present = cursor.getColumnCount() < 7 || cursor.getInt(6) != 0;
            out.add(new MediaItem(cursor.getString(0), cursor.getString(1), cursor.getString(2), cursor.getString(3),
                    cursor.isNull(4) ? null : cursor.getLong(4), cursor.isNull(5) ? null : cursor.getLong(5), present));
        }
    }
}
