// Adapted from Termux Launcher (PickleHik3/termux-launcher, GPL-3.0),
// com.termux.app.terminal.inappkeyboard.touch and juloo.keyboard2.TapGeometry.
package juloo.keyboard2;

import static juloo.keyboard2.TapModelTest.BACKSPACE;
import static juloo.keyboard2.TapModelTest.SPACE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TouchEngineTest
{
  private static final int B = 4;
  private final TapGeometry g = TapModelTest.spaceGrid();
  private final GridMemory grid = new GridMemory(new TapModel(g.keyCount));
  private LearningGate gate = new LearningGate(0, 0, false);
  private TouchEngine engine = new TouchEngine(gate);
  private long now = 1_000_000L;

  private void activeGate()
  {
    gate = new LearningGate(LearningGate.WARM_UP_TAPS, 0, false);
    engine = new TouchEngine(gate);
  }

  private void release(int key, float x, float y, long gapMs)
  {
    long down = now + gapMs;
    now = down + 50L;
    engine.onRelease(grid, g, new Tap(key, key, x, y, down, now));
  }

  /** Hit {@code hit} low on its key, Backspace, then the centre of {@code meant}. */
  private void takeBack(int hit, int meant)
  {
    release(hit, g.centerX(hit), 1.1f, 3_000L);
    release(BACKSPACE, 0.5f, 1.8f, 300L);
    release(meant, g.centerX(meant), g.centerY(meant), 300L);
  }

  @Test
  public void aTakeBackTeachesTheRetypedKeyAtWeightThree()
  {
    takeBack(B, SPACE);
    engine.interrupt();
    assertEquals(0f, grid.model().counts()[B], 0f);
    assertEquals(TouchEngine.TAKE_BACK_WEIGHT + 1f, grid.model().counts()[SPACE], 0f);
    assertEquals(1, gate.warmUpTakeBacks());
    assertEquals(2, gate.warmUpTaps());
  }

  @Test
  public void warmUpLearnsButNeverCorrects()
  {
    for (int i = 0; i < 100; i++)
      takeBack(B, SPACE);
    assertEquals(LearningGate.STATE_LEARNING, gate.state());
    assertEquals(B, engine.resolve(grid, g, B, 4.5f, 1.15f));
  }

  @Test
  public void learnedTakeBacksCorrectTheLowEdgeOfBIntoSpace()
  {
    activeGate();
    for (int i = 0; i < 100; i++)
      takeBack(B, SPACE);
    assertTrue(gate.isCorrecting());
    assertEquals(SPACE, engine.resolve(grid, g, B, 4.5f, 1.1f));
    assertEquals(B, engine.resolve(grid, g, B, 4.5f, 0.6f));
  }

  @Test
  public void retypingTheSameKeyIsEditingNotATakeBack()
  {
    takeBack(B, B);
    engine.interrupt();
    assertEquals(0, gate.warmUpTakeBacks());
    assertEquals(0f, grid.model().counts()[SPACE], 0f);
  }

  @Test
  public void aSlowRetypeIsNotATakeBack()
  {
    release(B, 4.5f, 1.1f, 3_000L);
    release(BACKSPACE, 0.5f, 1.8f, 300L);
    release(SPACE, 4.5f, 1.8f, TouchEngine.TAKE_BACK_WINDOW_MS + 100L);
    engine.interrupt();
    assertEquals(0, gate.warmUpTakeBacks());
    // The erased miss is dropped; the space typed after the pause lands.
    assertEquals(0f, grid.model().counts()[B], 0f);
    assertEquals(1f, grid.model().counts()[SPACE], 0f);
  }
}
