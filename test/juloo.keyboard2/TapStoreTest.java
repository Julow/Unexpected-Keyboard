// Adapted from Termux Launcher (PickleHik3/termux-launcher, GPL-3.0),
// com.termux.app.terminal.inappkeyboard.touch and juloo.keyboard2.TapGeometry.
package juloo.keyboard2;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.io.IOException;
import java.util.Arrays;
import org.junit.Test;

public class TapStoreTest
{
  private final TapGeometry g = TapModelTest.spaceGrid();

  private TapStore trained()
  {
    TapStore store = new TapStore();
    TapModelTest.teach(store.grid(g).model(), g, 4, 0.1f, 0.3f, 50);
    TapModelTest.teach(store.grid(g).model(), g, TapModelTest.SPACE, 0f, -0.4f, 30);
    LearningGateTest.type(store.gate, 120, 10);
    return store;
  }

  @Test
  public void roundTripKeepsSumsAndWarmUp() throws IOException
  {
    TapStore store = trained();
    TapStore copy = TapStore.fromBytes(store.toBytes());
    TapModel a = store.grid(g).model(), b = copy.grid(g).model();
    assertArrayEquals(a.counts(), b.counts(), 0f);
    assertArrayEquals(a.sumX(), b.sumX(), 0f);
    assertArrayEquals(a.sumY(), b.sumY(), 0f);
    assertEquals(store.gate.warmUpTaps(), copy.gate.warmUpTaps());
    assertEquals(store.gate.warmUpTakeBacks(), copy.gate.warmUpTakeBacks());
    assertEquals(store.gate.state(), copy.gate.state());
    assertArrayEquals(store.toBytes(), copy.toBytes());
  }

  @Test
  public void roundTripKeepsAPausedGate() throws IOException
  {
    TapStore store = new TapStore();
    LearningGateTest.type(store.gate, LearningGate.WARM_UP_TAPS, 0);
    LearningGateTest.type(store.gate, LearningGate.DRIFT_WINDOW, 10);
    assertEquals(LearningGate.STATE_PAUSED, store.gate.state());
    assertEquals(LearningGate.STATE_PAUSED,
        TapStore.fromBytes(store.toBytes()).gate.state());
  }

  @Test(expected = IOException.class)
  public void truncatedBytesAreRejected() throws IOException
  {
    byte[] bytes = trained().toBytes();
    TapStore.fromBytes(Arrays.copyOf(bytes, bytes.length - 3));
  }
}
