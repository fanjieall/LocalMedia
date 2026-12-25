package lab.tvmedia;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class BrowserRules {
    public static final long SLIDESHOW_DELAY_MILLIS = 5000;
    public static final long VIDEO_SEEK_STEP_MILLIS = 10000;
    public static final long VIDEO_CONTROLS_AUTO_HIDE_MILLIS = 5000;

    private BrowserRules() { }

    public static boolean isImageMime(String mime) {
        return "image/jpeg".equalsIgnoreCase(mime) || "image/png".equalsIgnoreCase(mime);
    }

    public static boolean isVideoMime(String mime) {
        return mime != null && mime.regionMatches(true, 0, "video/", 0, 6);
    }

    public static long seekTarget(long currentMillis, long deltaMillis, long durationMillis) {
        long requested = Math.max(0L, currentMillis) + deltaMillis;
        long upper = durationMillis > 0 ? durationMillis : Long.MAX_VALUE;
        return Math.max(0L, Math.min(upper, requested));
    }

    public static String formatTime(long millis) {
        if (millis < 0) return "--:--";
        long totalSeconds = millis / 1000;
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        if (hours > 0) return String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds);
        return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
    }

    public static List<MediaEntry> sorted(List<MediaEntry> entries) {
        List<MediaEntry> result = new ArrayList<>(entries);
        result.sort(Comparator.comparingInt((MediaEntry entry) ->
                entry.kind == MediaEntry.Kind.DIRECTORY ? 0 : 1)
                .thenComparing(entry -> entry.modifiedMillis, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(entry -> entry.name, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(entry -> entry.name)
                .thenComparing(entry -> entry.location));
        return result;
    }

    public static String normalizedDirectory(String directory) {
        if (directory == null || directory.isEmpty()) return "";
        if (directory.startsWith("/") || directory.contains("\\")) {
            throw new IllegalArgumentException("Invalid relative directory");
        }
        StringBuilder result = new StringBuilder();
        for (String segment : directory.split("/")) {
            if ("..".equals(segment) || ".".equals(segment)) {
                throw new IllegalArgumentException("Invalid relative directory");
            }
            if (!segment.isEmpty()) result.append(segment).append('/');
        }
        return result.toString();
    }

    public static int imageIndex(int current, int delta, int count, boolean loop) {
        if (count <= 0) return -1;
        int requested = current + delta;
        return loop ? Math.floorMod(requested, count) : Math.max(0, Math.min(count - 1, requested));
    }
}
