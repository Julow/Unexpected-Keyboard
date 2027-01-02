// Adapted from Termux Launcher (PickleHik3/termux-launcher, GPL-3.0),
// com.termux.app.terminal.inappkeyboard.touch and juloo.keyboard2.TapGeometry.
package juloo.keyboard2;

final class LearningGate {

    public static final int STATE_LEARNING = 0;
    public static final int STATE_ACTIVE = 1;
    public static final int STATE_PAUSED = 2;

    public static final int WARM_UP_TAPS = 1_000;
    public static final int DRIFT_WINDOW = 500;
    public static final double DRIFT_RISE = 1.2;
    public static final double DRIFT_CHANCE_SIGMAS = 2.33;
    public static final int DRIFT_CHANCE_MARGIN = 1;
    public static final int WINDOW_WORDS = (DRIFT_WINDOW + 63) / 64;

    private int mState = STATE_LEARNING;
    private int mWarmTaps;
    private int mWarmTakeBacks;
    private float mBaseline;
    private final long[] mWindow = new long[WINDOW_WORDS];
    private int mWindowNext;
    private int mWindowFill;
    private int mWindowTakeBacks;

    // Only aggregate warm-up counts and pause state survive process death.
    LearningGate(int taps, int errors, boolean paused) {
        if (taps < 0 || taps > WARM_UP_TAPS || errors < 0 || errors > taps)
            throw new IllegalArgumentException();
        mWarmTaps = taps;
        mWarmTakeBacks = errors;
        if (taps == WARM_UP_TAPS) {
            mBaseline = errors * 100f / taps;
            mState = paused ? STATE_PAUSED : STATE_ACTIVE;
        }
    }

    public int state() {
        return mState;
    }

    public boolean isCorrecting() {
        return mState == STATE_ACTIVE;
    }

    public int warmUpTaps() {
        return mWarmTaps;
    }

    public int warmUpTakeBacks() {
        return mWarmTakeBacks;
    }

    public void onTakeBack() {
        switch (mState) {
            case STATE_LEARNING:
                if (mWarmTakeBacks < mWarmTaps)
                    mWarmTakeBacks++;
                break;
            case STATE_ACTIVE:
                if (mWindowFill == 0)
                    return;
                int last = (mWindowNext + DRIFT_WINDOW - 1) % DRIFT_WINDOW;
                if (!bit(last)) {
                    setBit(last, true);
                    mWindowTakeBacks++;
                }
                checkDrift();
                break;
            default:
                break;
        }
    }

    public void onTap() {
        switch (mState) {
            case STATE_LEARNING:
                mWarmTaps++;
                if (mWarmTaps >= WARM_UP_TAPS) {
                    mBaseline = mWarmTakeBacks * 100f / mWarmTaps;
                    mState = STATE_ACTIVE;
                }
                break;
            case STATE_ACTIVE:
                if (bit(mWindowNext)) {
                    setBit(mWindowNext, false);
                    mWindowTakeBacks--;
                }
                mWindowNext = (mWindowNext + 1) % DRIFT_WINDOW;
                if (mWindowFill < DRIFT_WINDOW)
                    mWindowFill++;
                checkDrift();
                break;
            default:
                break;
        }
    }

    private void checkDrift() {
        if (mWindowFill < DRIFT_WINDOW)
            return;
        if (isDrift(mWindowTakeBacks, mBaseline))
            mState = STATE_PAUSED;
    }

    static boolean isDrift(int takeBacks, float baseline) {
        double expected = baseline * DRIFT_WINDOW / 100.0;
        double chance = expected + DRIFT_CHANCE_SIGMAS * Math.sqrt(Math.max(expected, 1.0))
            + DRIFT_CHANCE_MARGIN;
        return takeBacks >= expected * DRIFT_RISE - 1e-9 && takeBacks >= chance - 1e-9;
    }

    private boolean bit(int slot) {
        return (mWindow[slot >>> 6] & (1L << (slot & 63))) != 0;
    }

    private void setBit(int slot, boolean on) {
        if (on) mWindow[slot >>> 6] |= 1L << (slot & 63);
        else mWindow[slot >>> 6] &= ~(1L << (slot & 63));
    }
}
