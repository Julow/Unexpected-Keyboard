// Adapted from Termux Launcher (PickleHik3/termux-launcher, GPL-3.0),
// com.termux.app.terminal.inappkeyboard.touch and juloo.keyboard2.TapGeometry.
package juloo.keyboard2;

import android.view.KeyEvent;
import java.util.List;

/** Rendered grid in key widths on both axes, keyed by structure, not labels. */
final class TapGeometry
{
  public static final int ROLE_OTHER = 0;
  public static final int ROLE_CHAR = 1;
  public static final int ROLE_SPACE = 2;
  public static final int ROLE_ESC = 3;
  public static final int ROLE_TAB = 4;
  public static final int ROLE_BACKSPACE = 5;

  public final int keyCount;
  public final float[] left;
  public final float[] top;
  public final float[] right;
  public final float[] bottom;
  public final int[] row;
  public final int[] role;
  public final boolean[] correctable;
  public final String signature;
  final KeyboardData.Key[] keys;

  TapGeometry(int keyCount, float[] left, float[] top, float[] right,
      float[] bottom, int[] row, int[] role, String signature,
      KeyboardData.Key[] keys)
  {
    this.keyCount = keyCount;
    this.left = left;
    this.top = top;
    this.right = right;
    this.bottom = bottom;
    this.row = row;
    this.role = role;
    this.signature = signature;
    this.keys = keys;
    correctable = new boolean[keyCount];
    for (int i = 0; i < keyCount; i++)
      correctable[i] = isCorrectableRole(role[i]);
  }

  public static boolean isCorrectableRole(int role)
  {
    return role == ROLE_CHAR || role == ROLE_SPACE || role == ROLE_ESC
      || role == ROLE_TAB;
  }

  static int roleOf(KeyValue kv)
  {
    if (kv == null)
      return ROLE_OTHER;
    switch (kv.getKind())
    {
      case Char:
        return kv.getChar() == ' ' ? ROLE_SPACE : ROLE_CHAR;
      case Editing:
        switch (kv.getEditing())
        {
          case SPACE_BAR: return ROLE_SPACE;
          case BACKSPACE: return ROLE_BACKSPACE;
          default: return ROLE_OTHER;
        }
      case Keyevent:
        switch (kv.getKeyevent())
        {
          case KeyEvent.KEYCODE_ESCAPE: return ROLE_ESC;
          case KeyEvent.KEYCODE_TAB: return ROLE_TAB;
          case KeyEvent.KEYCODE_DEL: return ROLE_BACKSPACE;
          default: return ROLE_OTHER;
        }
      default:
        return ROLE_OTHER;
    }
  }

  public float centerX(int i) { return (left[i] + right[i]) * 0.5f; }
  public float centerY(int i) { return (top[i] + bottom[i]) * 0.5f; }
  public float width(int i) { return right[i] - left[i]; }
  public float height(int i) { return bottom[i] - top[i]; }

  public boolean contains(int i, float x, float y)
  {
    return x >= left[i] && x < right[i] && y >= top[i] && y < bottom[i];
  }

  int indexOf(KeyboardData.Key key)
  {
    for (int i = 0; i < keyCount; i++)
      if (keys[i] == key)
        return i;
    return -1;
  }

  static TapGeometry of(KeyboardData keyboard, float rowHeightPx, float keyWidthPx)
  {
    int n = 0;
    for (KeyboardData.Row r : keyboard.rows)
      n += r.keys.size();
    float[] left = new float[n], top = new float[n], right = new float[n],
      bottom = new float[n];
    int[] row = new int[n];
    int[] role = new int[n];
    KeyboardData.Key[] keys = new KeyboardData.Key[n];
    float rowHeight = rowHeightPx / keyWidthPx;
    float y = 0f;
    int i = 0;
    // Hashes only the layout's own units, never the pixel metrics, so the
    // signature survives a resize.
    long hash = 17;
    List<KeyboardData.Row> rows = keyboard.rows;
    for (int ri = 0; ri < rows.size(); ri++)
    {
      KeyboardData.Row r = rows.get(ri);
      float rowTop = y + r.shift * rowHeight;
      float rowBottom = rowTop + r.height * rowHeight;
      hash = hash * 31 + r.keys.size();
      hash = hash * 31 + Float.floatToIntBits(r.shift);
      hash = hash * 31 + Float.floatToIntBits(r.height);
      float x = 0f;
      for (KeyboardData.Key k : r.keys)
      {
        float xLeft = x + k.shift;
        float xRight = xLeft + k.width;
        left[i] = xLeft; right[i] = xRight; top[i] = rowTop; bottom[i] = rowBottom;
        row[i] = ri;
        keys[i] = k;
        role[i] = roleOf(k.keys[0]);
        hash = hash * 31 + Float.floatToIntBits(k.shift);
        hash = hash * 31 + Float.floatToIntBits(k.width);
        hash = hash * 31 + role[i];
        x = xRight;
        i++;
      }
      y = rowBottom;
    }
    String signature = n + ":" + rows.size() + ":" + Long.toHexString(hash);
    return new TapGeometry(n, left, top, right, bottom, row, role, signature, keys);
  }
}
