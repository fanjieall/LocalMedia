package lab.tvmedia;

import android.os.Handler;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ExecutorService;

public final class LibraryScanner {
    public interface Sink {
        void onScanned(String scope, int itemCount, List<String> removedKeys);
    }

    private static final long DEBOUNCE_MILLIS = 15_000;
    private static final long PERIODIC_MILLIS = 10 * 60_000L;
    private static final int TREE_MAX_ENTRIES = 1500;
    private static final int TREE_MAX_DEPTH = 4;

    private final MediaRepository repository;
    private final MetadataStore store;
    private final ExecutorService worker;
    private final Handler main;
    private final Sink sink;
    private MediaRepository.Source lastSource;
    private boolean lastImages;
    private boolean lastVideos;
    private long lastStart;
    private boolean running;
    private boolean staleRequested;
    private boolean closed;

    private final Runnable periodic = this::scheduleNow;

    public LibraryScanner(MediaRepository repository, MetadataStore store, ExecutorService worker,
                          Handler main, Sink sink) {
        this.repository = repository;
        this.store = store;
        this.worker = worker;
        this.main = main;
        this.sink = sink;
    }

    public void schedule(MediaRepository.Source source, boolean includeImages, boolean includeVideos) {
        if (closed || source == null) return;
        boolean sameSource = lastSource != null && scopeOf(lastSource).equals(scopeOf(source));
        lastSource = source;
        lastImages = includeImages;
        lastVideos = includeVideos;
        if (!sameSource) {
            main.removeCallbacks(periodic);
            kick();
            return;
        }
        kick();
    }

    public void scheduleNow() {
        if (closed || lastSource == null) return;
        kick();
    }

    private void kick() {
        if (running) {
            staleRequested = true;
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastStart < DEBOUNCE_MILLIS) {
            main.removeCallbacks(periodic);
            main.postDelayed(periodic, DEBOUNCE_MILLIS - (now - lastStart));
            return;
        }
        lastStart = now;
        running = true;
        MediaRepository.Source source = lastSource;
        boolean images = lastImages;
        boolean videos = lastVideos;
        worker.execute(() -> run(source, images, videos));
    }

    private void run(MediaRepository.Source source, boolean includeImages, boolean includeVideos) {
        String scope = scopeOf(source);
        List<String> removed = new ArrayList<>();
        int count = 0;
        try {
            List<MetadataStore.ScanItem> items = new ArrayList<>();
            if (source.tree == null) {
                ImageIndex fresh = repository.index(source, includeImages, includeVideos);
                for (ImageIndex.Row row : fresh.rows()) {
                    MediaEntry entry = row.entry;
                    if (entry.kind == MediaEntry.Kind.DIRECTORY) continue;
                    items.add(toItem(scope, entry, null));
                }
            } else {
                walkTree(source, items);
            }
            removed = store.replaceScan(scope, items, System.currentTimeMillis());
            count = items.size();
        } catch (IOException | RuntimeException failure) {
            android.util.Log.w("TV-SCAN", "scan failed for " + scope + ": " + failure);
        }
        int total = count;
        List<String> vanished = removed;
        main.post(() -> {
            running = false;
            if (closed) return;
            sink.onScanned(scope, total, vanished);
            main.removeCallbacks(periodic);
            main.postDelayed(periodic, PERIODIC_MILLIS);
            if (staleRequested) {
                staleRequested = false;
                kick();
            }
        });
    }

    private void walkTree(MediaRepository.Source source, List<MetadataStore.ScanItem> out) {
        Deque<Object[]> queue = new ArrayDeque<>();
        queue.add(new Object[]{source.root, 0});
        while (!queue.isEmpty() && out.size() < TREE_MAX_ENTRIES) {
            Object[] frame = queue.poll();
            String location = (String) frame[0];
            int depth = (Integer) frame[1];
            List<MediaEntry> children;
            try {
                children = repository.children(source, location, null);
            } catch (IOException | RuntimeException failure) {
                continue;
            }
            for (MediaEntry entry : children) {
                if (out.size() >= TREE_MAX_ENTRIES) return;
                if (entry.kind == MediaEntry.Kind.DIRECTORY) {
                    if (depth < TREE_MAX_DEPTH) queue.add(new Object[]{entry.location, depth + 1});
                } else {
                    out.add(toItem(scopeOf(source), entry, null));
                }
            }
        }
    }

    private MetadataStore.ScanItem toItem(String scope, MediaEntry entry, String mime) {
        return new MetadataStore.ScanItem(MetadataRules.keyForLocation(entry.location), scope,
                entry.location, entry.name, entry.kind.name(), mime, entry.modifiedMillis, entry.durationMillis);
    }

    private static String scopeOf(MediaRepository.Source source) {
        return source.tree == null ? "library:" + source.volume : "tree:" + source.tree;
    }

    public void close() {
        closed = true;
        main.removeCallbacks(periodic);
    }
}
