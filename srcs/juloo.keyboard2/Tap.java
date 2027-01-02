// Adapted from Termux Launcher (PickleHik3/termux-launcher, GPL-3.0),
// com.termux.app.terminal.inappkeyboard.touch and juloo.keyboard2.TapGeometry.
package juloo.keyboard2;

final class Tap {

    public final int rawIndex;
    public final int committedIndex;
    public final float x;
    public final float y;
    public final long downAtMs;
    public final long upAtMs;
    public Tap(int rawIndex, int committedIndex, float x, float y, long downAtMs, long upAtMs) {
        this.rawIndex = rawIndex;
        this.committedIndex = committedIndex;
        this.x = x;
        this.y = y;
        this.downAtMs = downAtMs;
        this.upAtMs = upAtMs;
    }
}
