// Adapted from Termux Launcher (PickleHik3/termux-launcher, GPL-3.0),
// com.termux.app.terminal.inappkeyboard.touch and juloo.keyboard2.TapGeometry.
package juloo.keyboard2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LearningGateTest
{
  /** {@code taps} taps, every {@code every}th preceded by a take-back. */
  static void type(LearningGate gate, int taps, int every)
  {
    for (int i = 1; i <= taps; i++)
    {
      if (every > 0 && i % every == 0)
        gate.onTakeBack();
      gate.onTap();
    }
  }

  @Test
  public void warmUpGatesCorrectionUntilItsLastTap()
  {
    LearningGate gate = new LearningGate(0, 0, false);
    type(gate, LearningGate.WARM_UP_TAPS - 1, 50);
    assertFalse(gate.isCorrecting());
    assertEquals(LearningGate.STATE_LEARNING, gate.state());
    type(gate, 1, 0);
    assertTrue(gate.isCorrecting());
    assertEquals(LearningGate.WARM_UP_TAPS, gate.warmUpTaps());
    assertEquals(19, gate.warmUpTakeBacks());
  }

  @Test
  public void aClearlyWorseWindowPausesCorrection()
  {
    LearningGate gate = new LearningGate(0, 0, false);
    type(gate, LearningGate.WARM_UP_TAPS, 50); // 2 per 100
    type(gate, LearningGate.DRIFT_WINDOW, 50);
    assertTrue(gate.isCorrecting());
    type(gate, LearningGate.DRIFT_WINDOW, 20); // 5 per 100
    assertEquals(LearningGate.STATE_PAUSED, gate.state());
    assertFalse(gate.isCorrecting());
  }

  @Test
  public void driftNeedsBothTheRiseAndTheChanceMargin()
  {
    assertFalse(LearningGate.isDrift(12, 2f));
    assertFalse(LearningGate.isDrift(18, 2f));
    assertTrue(LearningGate.isDrift(19, 2f));
    assertFalse(LearningGate.isDrift(3, 0f));
    assertTrue(LearningGate.isDrift(4, 0f));
    assertFalse(LearningGate.isDrift(124, 20f));
    assertTrue(LearningGate.isDrift(125, 20f));
  }

  @Test
  public void restoredCountsResumeTheSameState()
  {
    assertEquals(LearningGate.STATE_LEARNING, new LearningGate(500, 10, false).state());
    assertEquals(LearningGate.STATE_ACTIVE,
        new LearningGate(LearningGate.WARM_UP_TAPS, 10, false).state());
    assertEquals(LearningGate.STATE_PAUSED,
        new LearningGate(LearningGate.WARM_UP_TAPS, 10, true).state());
  }

  @Test(expected = IllegalArgumentException.class)
  public void rejectsMoreTakeBacksThanTaps()
  {
    new LearningGate(5, 6, false);
  }
}
