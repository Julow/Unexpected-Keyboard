// Adapted from Termux Launcher (PickleHik3/termux-launcher, GPL-3.0),
// com.termux.app.terminal.inappkeyboard.touch and juloo.keyboard2.TapGeometry.
package juloo.keyboard2;

import java.util.Arrays;

/** Shrink sparse key biases toward their row-third mean. Y offsets use key heights. */
final class TapModel {

    static final float SHRINK_TAPS = 20f;
    static final float MAX_SHIFT_FRACTION = 0.3f;
    static final int FORGET_AT = 400;

    private final int mKeyCount;
    private final float[] mCount;
    private final float[] mSumX;
    private final float[] mSumY;

    private final float[] mPriorX;
    private final float[] mPriorY;
    private boolean mPriorsValid;
    private TapGeometry mGroupsFor;
    private KeyGroups mGroups;

    public TapModel(int keyCount) {
        this(new float[keyCount], new float[keyCount], new float[keyCount]);
    }

    public TapModel(float[] count, float[] sumX, float[] sumY) {
        if (count.length != sumX.length || count.length != sumY.length)
            throw new IllegalArgumentException("mismatched statistics");
        mKeyCount = count.length;
        mCount = count.clone();
        mSumX = sumX.clone();
        mSumY = sumY.clone();
        mPriorX = new float[mKeyCount];
        mPriorY = new float[mKeyCount];
    }

    public int keyCount() {
        return mKeyCount;
    }

    public float[] counts() {
        return mCount.clone();
    }

    public float[] sumX() {
        return mSumX.clone();
    }

    public float[] sumY() {
        return mSumY.clone();
    }

    public boolean observe(TapGeometry geometry, int index, float x, float y, float weight) {
        if (!valid(geometry, index) || !geometry.correctable[index] || !(weight > 0f)
            || !(geometry.height(index) > 0f))
            return false;
        KeyGroups groups = groups(geometry);
        if (mCount[index] >= FORGET_AT) {
            mCount[index] *= 0.5f;
            mSumX[index] *= 0.5f;
            mSumY[index] *= 0.5f;
        }
        mCount[index] += weight;
        if (!groups.wide[index])
            mSumX[index] += weight * (x - geometry.centerX(index));
        mSumY[index] += weight * (y - geometry.centerY(index)) / geometry.height(index);
        mPriorsValid = false;
        return true;
    }

    public int resolve(TapGeometry geometry, int rawIndex, float x, float y) {
        if (!valid(geometry, rawIndex) || !geometry.correctable[rawIndex])
            return rawIndex;
        ensurePriors(geometry);
        int best = rawIndex;
        float bestDepth = 0f;
        for (int n = 0; n < geometry.keyCount; n++) {
            if (n == rawIndex || !geometry.correctable[n])
                continue;
            float bx = clamp((ownBiasX(rawIndex) + ownBiasX(n)) * 0.5f,
                MAX_SHIFT_FRACTION * Math.min(geometry.width(rawIndex), geometry.width(n)));
            // Stored in each key's heights; the pair's border moves in the grid's units.
            float by = clamp((ownBiasY(rawIndex) * geometry.height(rawIndex)
                    + ownBiasY(n) * geometry.height(n)) * 0.5f,
                MAX_SHIFT_FRACTION * Math.min(geometry.height(rawIndex), geometry.height(n)));
            if (bx == 0f && by == 0f)
                continue;
            float qx = x - bx;
            float qy = y - by;
            if (!geometry.contains(n, qx, qy))
                continue;
            float depth = Math.min(
                Math.min(qx - geometry.left[n], geometry.right[n] - qx),
                Math.min(qy - geometry.top[n], geometry.bottom[n] - qy));
            if (depth > bestDepth) {
                bestDepth = depth;
                best = n;
            }
        }
        return best;
    }

    private float ownBiasX(int i) {
        int g = mGroups.group[i];
        if (g < 0 || mGroups.wide[i])
            return 0f;
        return (mSumX[i] + SHRINK_TAPS * mPriorX[g]) / (mCount[i] + SHRINK_TAPS);
    }

    private float ownBiasY(int i) {
        int g = mGroups.group[i];
        if (g < 0)
            return 0f;
        return (mSumY[i] + SHRINK_TAPS * mPriorY[g]) / (mCount[i] + SHRINK_TAPS);
    }

    private void ensurePriors(TapGeometry geometry) {
        KeyGroups groups = groups(geometry);
        if (mPriorsValid)
            return;
        int count = groups.groupCount;
        Arrays.fill(mPriorX, 0, count, 0f);
        Arrays.fill(mPriorY, 0, count, 0f);
        for (int g = 0; g < count; g++) {
            if (groups.members[g] < 2)
                continue;
            float n = 0f, sx = 0f, sy = 0f;
            for (int i = 0; i < mKeyCount; i++) {
                if (groups.group[i] != g)
                    continue;
                n += mCount[i];
                sx += mSumX[i];
                sy += mSumY[i];
            }
            mPriorX[g] = sx / (n + SHRINK_TAPS);
            mPriorY[g] = sy / (n + SHRINK_TAPS);
        }
        mPriorsValid = true;
    }

    private KeyGroups groups(TapGeometry geometry) {
        if (mGroupsFor != geometry) {
            mGroups = KeyGroups.of(geometry);
            mGroupsFor = geometry;
            mPriorsValid = false;
        }
        return mGroups;
    }

    private static float clamp(float value, float limit) {
        return Math.max(-limit, Math.min(limit, value));
    }

    private boolean valid(TapGeometry geometry, int index) {
        return geometry != null && geometry.keyCount == mKeyCount
            && index >= 0 && index < mKeyCount;
    }

}
