package lab.tvmedia;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ImageIndex {
    public static final class Row {
        public final String directory;
        public final MediaEntry entry;

        public Row(String directory, MediaEntry entry) {
            this.directory = BrowserRules.normalizedDirectory(directory);
            this.entry = entry;
        }
    }

    private final List<Row> rows;
    public final int skippedRows;

    public ImageIndex(List<Row> rows) {
        this(rows, 0);
    }

    public ImageIndex(List<Row> rows, int skippedRows) {
        this.rows = new ArrayList<>(rows);
        this.skippedRows = skippedRows;
    }

    public List<Row> rows() {
        return new ArrayList<>(rows);
    }

    public List<MediaEntry> children(String directory) {
        String current = BrowserRules.normalizedDirectory(directory);
        Map<String, MediaEntry> folders = new LinkedHashMap<>();
        List<MediaEntry> result = new ArrayList<>();
        for (Row row : rows) {
            if (!row.directory.startsWith(current)) continue;
            String remaining = row.directory.substring(current.length());
            if (remaining.isEmpty()) {
                result.add(row.entry);
            } else {
                String name = remaining.substring(0, remaining.indexOf('/'));
                String child = current + name + '/';
                folders.putIfAbsent(child, new MediaEntry(child, name, MediaEntry.Kind.DIRECTORY, null));
            }
        }
        result.addAll(folders.values());
        return BrowserRules.sorted(result);
    }
}
