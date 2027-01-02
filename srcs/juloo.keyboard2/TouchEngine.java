// Adapted from Termux Launcher (PickleHik3/termux-launcher, GPL-3.0),
// com.termux.app.terminal.inappkeyboard.touch and juloo.keyboard2.TapGeometry.
package juloo.keyboard2;

/** Hold eight taps until final. Only a single neighbouring difference on retype
 * trains a take-back. Erased taps never train their original key. */
final class TouchEngine {

    public static final long TAKE_BACK_WINDOW_MS = 2_000L;
    public static final float TAKE_BACK_WEIGHT = 3f;
    public static final float OUTLIER_DISTANCE = 0.5f;
    public static final int HOLD = 8;

    private static final class Held {
        final GridMemory grid;
        final TapGeometry geometry;
        final Tap tap;

        Held(GridMemory grid, TapGeometry geometry, Tap tap) {
            this.grid = grid;
            this.geometry = geometry;
            this.tap = tap;
        }
    }

    private final LearningGate mGate;
    private final Held[] mHeld = new Held[HOLD];
    private int mHeldCount;
    private final Held[] mErased = new Held[HOLD];
    private int mErasedCount;
    private int mRetyped;
    private int mDifferAt = -1;
    private int mDifferMeant;
    private boolean mHasLastUp;
    private long mLastUpAt;

    TouchEngine(LearningGate gate) {
        mGate = gate;
    }

    public int resolve(GridMemory grid, TapGeometry geometry, int rawIndex, float x, float y) {
        if (grid == null || geometry == null || !mGate.isCorrecting()
            || grid.keyCount() != geometry.keyCount)
            return rawIndex;
        return grid.model().resolve(geometry, rawIndex, x, y);
    }

    public void onRelease(GridMemory grid, TapGeometry geometry, Tap tap) {
        if (tap == null || grid == null || geometry == null
            || grid.keyCount() != geometry.keyCount
            || !inRange(geometry, tap.rawIndex) || !inRange(geometry, tap.committedIndex)) {
            interrupt();
            return;
        }
        // A pause, or a different grid, makes what is held final before this keystroke counts.
        if ((mHasLastUp && tap.downAtMs - mLastUpAt > TAKE_BACK_WINDOW_MS) || holdsOtherGrid(grid))
            interrupt();
        mHasLastUp = true;
        mLastUpAt = tap.upAtMs;

        if (geometry.role[tap.committedIndex] == TapGeometry.ROLE_BACKSPACE) {
            onBackspace();
            return;
        }
        if (!geometry.correctable[tap.rawIndex]
            || !geometry.correctable[tap.committedIndex]) {
            interrupt();
            return;
        }

        boolean holds = takesBack(geometry, tap.committedIndex);
        Held missed = null;
        int meant = -1;
        if (!holds) {
            // Esc or Tab: what came before is final.
            interrupt();
        } else if (mErasedCount > 0) {
            missed = retype(geometry, tap.committedIndex);
            meant = mDifferMeant;
        }

        if (missed != null) {
            endSequence();
            fileTakeBack(missed, meant, tap.upAtMs);
            mGate.onTakeBack();
        }
        mGate.onTap();
        Held held = new Held(grid, geometry, tap);
        if (holds)
            hold(held);
        else
            fileLanded(held);
    }

    public void interrupt() {
        endSequence();
        for (int i = 0; i < mHeldCount; i++) {
            fileLanded(mHeld[i]);
            mHeld[i] = null;
        }
        mHeldCount = 0;
    }

    private void onBackspace() {
        // A Backspace during the retype is editing; it starts a new run of its own.
        if (mRetyped > 0)
            endSequence();
        if (mHeldCount == 0) {
            // It erases text that is not held, so no retype can be matched against it.
            endSequence();
            return;
        }
        Held newest = mHeld[--mHeldCount];
        mHeld[mHeldCount] = null;
        // Each Backspace of a run moves one held tap here, so this never overflows.
        if (mErasedCount < HOLD)
            mErased[mErasedCount++] = newest;
    }

    private Held retype(TapGeometry geometry, int key) {
        Held erased = mErased[mErasedCount - 1 - mRetyped];
        int hit = erased.tap.committedIndex;
        if (hit != key) {
            if (mDifferAt >= 0 || !takesBack(erased.geometry, hit)
                || !KeyGroups.adjacent(geometry, hit, key)) {
                endSequence();
                return null;
            }
            mDifferAt = mRetyped;
            mDifferMeant = key;
        }
        mRetyped++;
        if (mRetyped < mErasedCount)
            return null;
        if (mDifferAt < 0) {
            // Retyped exactly what was erased: editing, nothing to learn.
            endSequence();
            return null;
        }
        return mErased[mErasedCount - 1 - mDifferAt];
    }

    private void endSequence() {
        for (int i = 0; i < mErasedCount; i++)
            mErased[i] = null;
        mErasedCount = 0;
        mRetyped = 0;
        mDifferAt = -1;
    }

    private void hold(Held held) {
        if (mHeldCount == HOLD) {
            // The oldest drops out of reach of any Backspace this can follow: it landed.
            fileLanded(mHeld[0]);
            System.arraycopy(mHeld, 1, mHeld, 0, HOLD - 1);
            mHeldCount--;
        }
        mHeld[mHeldCount++] = held;
    }

    private boolean holdsOtherGrid(GridMemory grid) {
        return (mHeldCount > 0 && mHeld[0].grid != grid)
            || (mErasedCount > 0 && mErased[0].grid != grid);
    }

    private void fileLanded(Held held) {
        TapGeometry geometry = held.geometry;
        int raw = held.tap.rawIndex;
        if (!geometry.correctable[raw])
            return;
        float dx = KeyGroups.isWide(geometry, raw) ? 0f : held.tap.x - geometry.centerX(raw);
        float dy = held.tap.y - geometry.centerY(raw);
        if (dx * dx + dy * dy > OUTLIER_DISTANCE * OUTLIER_DISTANCE)
            return;
        if (!held.grid.admit(raw, held.tap.upAtMs))
            return;
        held.grid.model().observe(geometry, raw, held.tap.x, held.tap.y, 1f);
    }

    private void fileTakeBack(Held missed, int meant, long nowMs) {
        TapGeometry geometry = missed.geometry;
        if (!missed.grid.admit(meant, nowMs))
            return;
        missed.grid.model().observe(geometry, meant, missed.tap.x, missed.tap.y,
            TAKE_BACK_WEIGHT);
    }

    private static boolean takesBack(TapGeometry geometry, int i) {
        int role = geometry.role[i];
        return role == TapGeometry.ROLE_CHAR || role == TapGeometry.ROLE_SPACE;
    }

    private static boolean inRange(TapGeometry geometry, int i) {
        return i >= 0 && i < geometry.keyCount;
    }
}
