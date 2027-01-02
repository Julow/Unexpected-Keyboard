// Adapted from Termux Launcher (PickleHik3/termux-launcher, GPL-3.0),
// com.termux.app.terminal.inappkeyboard.touch and juloo.keyboard2.TapGeometry.
package juloo.keyboard2;

import static juloo.keyboard2.TapGeometry.ROLE_BACKSPACE;
import static juloo.keyboard2.TapGeometry.ROLE_CHAR;
import static juloo.keyboard2.TapGeometry.ROLE_ESC;
import static juloo.keyboard2.TapGeometry.ROLE_OTHER;
import static juloo.keyboard2.TapGeometry.ROLE_SPACE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

public class TapModelTest
{
  static final int BACKSPACE = 9;
  static final int SPACE = 10;
  static final int ESC = 11;

  static TapGeometry geometry(float[] left, float[] top, float[] right,
      float[] bottom, int[] row, int[] role, String signature)
  {
    return new TapGeometry(left.length, left, top, right, bottom, row, role,
        signature, null);
  }

  /** 3x2 unit keys, index = row * 3 + column. Key 4 is not correctable. */
  static TapGeometry grid()
  {
    return geometry(new float[]{0, 1, 2, 0, 1, 2}, new float[]{0, 0, 0, 1, 1, 1},
        new float[]{1, 2, 3, 1, 2, 3}, new float[]{1, 1, 1, 2, 2, 2},
        new int[]{0, 0, 0, 1, 1, 1},
        new int[]{ROLE_CHAR, ROLE_CHAR, ROLE_CHAR, ROLE_CHAR, ROLE_OTHER, ROLE_CHAR},
        "test");
  }

  /** Row 0: nine unit characters, 1.2 tall. Row 1: backspace 0..1, space 1..8, Esc 8..9. */
  static TapGeometry spaceGrid()
  {
    int n = 12;
    float[] left = new float[n], right = new float[n], top = new float[n],
      bottom = new float[n];
    int[] row = new int[n], role = new int[n];
    for (int i = 0; i < 9; i++)
    {
      left[i] = i; right[i] = i + 1; top[i] = 0f; bottom[i] = 1.2f;
      role[i] = ROLE_CHAR;
    }
    float[][] spans = {{0, 1}, {1, 8}, {8, 9}};
    int[] roles = {ROLE_BACKSPACE, ROLE_SPACE, ROLE_ESC};
    for (int j = 0; j < 3; j++)
    {
      int i = 9 + j;
      left[i] = spans[j][0]; right[i] = spans[j][1];
      top[i] = 1.2f; bottom[i] = 2.4f; row[i] = 1; role[i] = roles[j];
    }
    return geometry(left, top, right, bottom, row, role, "space");
  }

  static void teach(TapModel model, TapGeometry g, int key, float dx, float dy, int taps)
  {
    for (int i = 0; i < taps; i++)
      model.observe(g, key, g.centerX(key) + dx, g.centerY(key) + dy, 1f);
  }

  @Test
  public void emptyModelLeavesEveryPressAlone()
  {
    TapGeometry g = grid();
    TapModel model = new TapModel(g.keyCount);
    for (int k = 0; k < g.keyCount; k++)
      assertEquals(k, model.resolve(g, k, g.right[k] - 0.01f, g.centerY(k)));
  }

  @Test
  public void learnedRightwardBiasMovesTheBorderRight()
  {
    TapGeometry g = grid();
    TapModel model = new TapModel(g.keyCount);
    teach(model, g, 0, 0.2f, 0f, 200);
    teach(model, g, 1, 0.2f, 0f, 200);
    assertEquals(0, model.resolve(g, 1, 1.05f, 0.5f));
    assertEquals(1, model.resolve(g, 1, 1.5f, 0.5f));
  }

  @Test
  public void borderShiftIsCappedToAFractionOfTheNarrowerKey()
  {
    TapGeometry g = grid();
    TapModel model = new TapModel(g.keyCount);
    teach(model, g, 0, 1f, 0f, 1000);
    teach(model, g, 1, 1f, 0f, 1000);
    // Bias near a full key, but the border moves only MAX_SHIFT_FRACTION (0.3).
    assertEquals(0, model.resolve(g, 1, 1.25f, 0.5f));
    assertEquals(1, model.resolve(g, 1, 1.35f, 0.5f));
  }

  @Test
  public void keyCentresStayPutWhateverWasLearned()
  {
    TapGeometry g = spaceGrid();
    TapModel model = new TapModel(g.keyCount);
    for (int k = 0; k < g.keyCount; k++)
    {
      float sign = k % 2 == 0 ? 1f : -1f;
      teach(model, g, k, sign * 3f, -sign * 3f, 500);
    }
    for (int k = 0; k < g.keyCount; k++)
      assertEquals(k, model.resolve(g, k, g.centerX(k), g.centerY(k)));
  }

  @Test
  public void neverCorrectsIntoOrOutOfANonCorrectableKey()
  {
    TapGeometry g = grid();
    TapModel model = new TapModel(g.keyCount);
    teach(model, g, 3, 0.25f, 0f, 500);
    teach(model, g, 5, 0.25f, 0f, 500);
    assertEquals(3, model.resolve(g, 3, 0.99f, 1.5f));
    assertEquals(4, model.resolve(g, 4, 1.01f, 1.5f));
    assertFalse(model.observe(g, 4, 1.9f, 1.5f, 1f));
    assertEquals(0f, model.counts()[4], 0f);
  }

  @Test
  public void forgetsGraduallyKeepingTheMean()
  {
    TapGeometry g = grid();
    TapModel model = new TapModel(g.keyCount);
    teach(model, g, 0, 0.2f, 0f, TapModel.FORGET_AT);
    teach(model, g, 0, 0.2f, 0f, 1);
    assertEquals(TapModel.FORGET_AT / 2f + 1f, model.counts()[0], 0f);
    assertEquals(0.2f, model.sumX()[0] / model.counts()[0], 1e-4f);
  }
}
