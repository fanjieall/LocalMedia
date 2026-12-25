package lab.tvmedia;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MediaRepository {
    public static final class Source {
        public final String label;
        public final String volume;
        public final Uri tree;
        public final String root;

        private Source(String label, String volume, Uri tree, String root) {
            this.label = label;
            this.volume = volume;
            this.tree = tree;
            this.root = root;
        }

        public static Source library(String label, String volume) {
            return new Source(label, volume, null, "");
        }

        public static Source tree(String label, Uri tree) {
            Uri root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
            return new Source(label, null, tree, root.toString());
        }
    }

    private final Context context;
    private final ContentResolver resolver;

    public MediaRepository(Context context) {
        this.context = context.getApplicationContext();
        resolver = this.context.getContentResolver();
    }

    public List<Source> librarySources() {
        List<String> volumes = new ArrayList<>(MediaStore.getExternalVolumeNames(context));
        Collections.sort(volumes);
        List<Source> result = new ArrayList<>();
        for (String volume : volumes) {
            String label = MediaStore.VOLUME_EXTERNAL_PRIMARY.equals(volume)
                    ? context.getString(R.string.internal_storage)
                    : context.getString(R.string.external_storage, volume);
            result.add(Source.library(label, volume));
        }
        return result;
    }

    public ImageIndex index(Source source, boolean includeImages, boolean includeVideos) throws IOException {
        List<ImageIndex.Row> rows = new ArrayList<>();
        int skippedRows = 0;
        if (includeImages) {
            skippedRows += collectRows(MediaStore.Images.Media.getContentUri(source.volume), MediaEntry.Kind.IMAGE, rows);
        }
        if (includeVideos) {
            skippedRows += collectRows(MediaStore.Video.Media.getContentUri(source.volume), MediaEntry.Kind.VIDEO, rows);
        }
        return new ImageIndex(rows, skippedRows);
    }

    private int collectRows(Uri collection, MediaEntry.Kind kind, List<ImageIndex.Row> rows) throws IOException {
        boolean video = kind == MediaEntry.Kind.VIDEO;
        String[] columns = video
                ? new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.RELATIVE_PATH,
                        MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.Video.Media.DURATION}
                : new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.RELATIVE_PATH,
                        MediaStore.MediaColumns.DATE_MODIFIED};
        int skippedRows = 0;
        try (Cursor cursor = resolver.query(collection, columns, null, null, null)) {
            if (cursor == null) throw new IOException("No media cursor");
            while (cursor.moveToNext()) {
                String mime = cursor.getString(2);
                boolean allowed = video ? BrowserRules.isVideoMime(mime) : BrowserRules.isImageMime(mime);
                if (!allowed) continue;
                String name = cursor.getString(1);
                long modified = cursor.isNull(4) ? 0 : cursor.getLong(4);
                Long duration = video && !cursor.isNull(5) && cursor.getLong(5) > 0 ? cursor.getLong(5) : null;
                MediaEntry entry = new MediaEntry(ContentUris.withAppendedId(collection, cursor.getLong(0)).toString(),
                        name == null ? Long.toString(cursor.getLong(0)) : name,
                        kind, modified > 0 && modified <= Long.MAX_VALUE / 1000 ? modified * 1000 : null, duration);
                try {
                    rows.add(new ImageIndex.Row(cursor.getString(3), entry));
                } catch (IllegalArgumentException invalidPath) {
                    skippedRows++;
                }
            }
        }
        return skippedRows;
    }

    public List<MediaEntry> children(Source source, String location, ImageIndex index) throws IOException {
        if (source.tree == null) {
            if (index == null) throw new IOException("Image index is unavailable");
            return index.children(location);
        }
        Uri parent = Uri.parse(location);
        Uri query = DocumentsContract.buildChildDocumentsUriUsingTree(source.tree, DocumentsContract.getDocumentId(parent));
        String[] columns = {DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED};
        List<MediaEntry> entries = new ArrayList<>();
        try (Cursor cursor = resolver.query(query, columns, null, null, null)) {
            if (cursor == null) throw new IOException("No directory cursor");
            while (cursor.moveToNext()) {
                String documentId = cursor.getString(0);
                String mime = cursor.getString(2);
                MediaEntry.Kind kind;
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    kind = MediaEntry.Kind.DIRECTORY;
                } else if (BrowserRules.isImageMime(mime)) {
                    kind = MediaEntry.Kind.IMAGE;
                } else if (BrowserRules.isVideoMime(mime)) {
                    kind = MediaEntry.Kind.VIDEO;
                } else {
                    continue;
                }
                if (documentId == null) continue;
                Uri child = DocumentsContract.buildDocumentUriUsingTree(source.tree, documentId);
                String name = cursor.getString(1);
                entries.add(new MediaEntry(child.toString(), name == null ? documentId : name, kind,
                        cursor.isNull(3) ? null : cursor.getLong(3)));
            }
        }
        return BrowserRules.sorted(entries);
    }
}
