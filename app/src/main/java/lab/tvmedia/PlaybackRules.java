package lab.tvmedia;

public final class PlaybackRules {
    public static final int LOOP_OFF = 0;
    public static final int LOOP_ONE = 1;
    public static final int LOOP_ALL = 2;
    public static final long SAVE_INTERVAL_MILLIS = 5000;

    private PlaybackRules() { }

    public static int cycleLoopMode(int mode) {
        if (mode == LOOP_OFF) return LOOP_ONE;
        if (mode == LOOP_ONE) return LOOP_ALL;
        return LOOP_OFF;
    }

    public static int loopLabelRes(int mode) {
        if (mode == LOOP_ONE) return R.string.loop_single;
        if (mode == LOOP_ALL) return R.string.loop_all;
        return R.string.loop_continuous;
    }

    /** Queue index to play after natural completion; -1 means stop at queue end. */
    public static int afterCompletion(int index, int count, int loopMode) {
        if (count <= 0 || index < 0 || index >= count) return -1;
        if (loopMode == LOOP_ONE) return index;
        int next = index + 1;
        if (next < count) return next;
        return loopMode == LOOP_ALL ? 0 : -1;
    }

    /** Manual previous/next step; wraps only when looping the whole queue. */
    public static int manualStep(int index, int delta, int count, int loopMode) {
        if (count <= 0) return -1;
        int target = index + delta;
        if (loopMode == LOOP_ALL) return Math.floorMod(target, count);
        return Math.max(0, Math.min(count - 1, target));
    }
}
