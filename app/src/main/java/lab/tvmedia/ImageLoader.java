package lab.tvmedia;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public final class ImageLoader implements AutoCloseable {
    public interface Callback { void loaded(Bitmap bitmap); }

    private final ContentResolver resolver;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService workers = Executors.newFixedThreadPool(2);
    private final ExecutorService fullImages = Executors.newSingleThreadExecutor();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicInteger cacheEpoch = new AtomicInteger();
    private final LruCache<String, Bitmap> thumbnails = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getAllocationByteCount(); }
    };

    public ImageLoader(ContentResolver resolver) { this.resolver = resolver; }

    public Future<?> load(String location, int width, int height, boolean cache, Callback callback) {
        if (closed.get()) return null;
        int request = cacheEpoch.get();
        String key = location + ':' + width + ':' + height;
        Bitmap existing = cache ? thumbnails.get(key) : null;
        if (existing != null) {
            callback.loaded(existing);
            return null;
        }
        return (cache ? workers : fullImages).submit(() -> {
            if (closed.get() || Thread.currentThread().isInterrupted() || (cache && request != cacheEpoch.get())) return;
            Bitmap result;
            try {
                ImageDecoder.Source source = ImageDecoder.createSource(resolver, Uri.parse(location));
                result = ImageDecoder.decodeBitmap(source, (decoder, info, ignoredSource) -> {
                    int originalWidth = info.getSize().getWidth();
                    int originalHeight = info.getSize().getHeight();
                    double scale = Math.min(1.0, Math.min((double) width / originalWidth, (double) height / originalHeight));
                    decoder.setTargetSize(Math.max(1, (int) (originalWidth * scale)), Math.max(1, (int) (originalHeight * scale)));
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                });
                if (Thread.currentThread().isInterrupted() || closed.get()) return;
                if (cache && request == cacheEpoch.get()) thumbnails.put(key, result);
            } catch (IOException | RuntimeException | OutOfMemoryError failure) {
                result = null;
            }
            Bitmap completed = result;
            if (!closed.get()) main.post(() -> {
                if (!closed.get() && (!cache || request == cacheEpoch.get())) callback.loaded(completed);
            });
        });
    }

    public void clear() {
        cacheEpoch.incrementAndGet();
        thumbnails.evictAll();
    }

    @Override public void close() {
        closed.set(true);
        workers.shutdownNow();
        fullImages.shutdownNow();
        main.removeCallbacksAndMessages(null);
        clear();
    }
}
