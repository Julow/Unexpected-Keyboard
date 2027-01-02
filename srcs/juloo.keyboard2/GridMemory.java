// Adapted from Termux Launcher (PickleHik3/termux-launcher, GPL-3.0),
// com.termux.app.terminal.inappkeyboard.touch and juloo.keyboard2.TapGeometry.
package juloo.keyboard2;

import java.util.Arrays;

final class GridMemory {

    public static final int MAX_OBSERVATIONS_PER_KEY_PER_MINUTE = 90;
    private static final long MINUTE_MS = 60_000L;

    private final TapModel mModel;
    private final long[] mMinute;
    private final int[] mUsed;

    GridMemory(TapModel model) {
        mModel = model;
        mMinute = new long[model.keyCount()];
        Arrays.fill(mMinute, Long.MIN_VALUE);
        mUsed = new int[model.keyCount()];
    }

    public TapModel model() {
        return mModel;
    }

    public int keyCount() {
        return mModel.keyCount();
    }

    boolean admit(int key, long nowMs) {
        if (key < 0 || key >= mUsed.length)
            return false;
        long minute = nowMs / MINUTE_MS;
        if (mMinute[key] != minute) {
            mMinute[key] = minute;
            mUsed[key] = 0;
        }
        if (mUsed[key] >= MAX_OBSERVATIONS_PER_KEY_PER_MINUTE)
            return false;
        mUsed[key]++;
        return true;
    }
}
