// Adapted from Termux Launcher (PickleHik3/termux-launcher, GPL-3.0),
// com.termux.app.terminal.inappkeyboard.touch and juloo.keyboard2.TapGeometry.
package juloo.keyboard2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Per-key sums for the most recently used grids, plus the warm-up counters.
 * Holds no key labels, text, timestamps or individual taps. */
final class TapStore
{
  static final int MAX_GRIDS = 8;
  static final int MAX_KEYS = 512;
  private static final int VERSION = 1;

  final LearningGate gate;
  private final LinkedHashMap<String, GridMemory> _grids =
    new LinkedHashMap<String, GridMemory>(16, 0.75f, true)
    {
      @Override
      protected boolean removeEldestEntry(Map.Entry<String, GridMemory> e)
      {
        return size() > MAX_GRIDS;
      }
    };

  TapStore() { this(new LearningGate(0, 0, false)); }
  private TapStore(LearningGate g) { gate = g; }

  GridMemory grid(TapGeometry geometry)
  {
    GridMemory m = _grids.get(geometry.signature);
    if (m == null || m.keyCount() != geometry.keyCount)
    {
      int n = geometry.keyCount;
      m = new GridMemory(new TapModel(new float[n], new float[n], new float[n]));
      _grids.put(geometry.signature, m);
    }
    return m;
  }

  byte[] toBytes()
  {
    try
    {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      DataOutputStream out = new DataOutputStream(bytes);
      out.writeInt(VERSION);
      out.writeInt(gate.warmUpTaps());
      out.writeInt(gate.warmUpTakeBacks());
      out.writeBoolean(gate.state() == LearningGate.STATE_PAUSED);
      out.writeInt(_grids.size());
      for (Map.Entry<String, GridMemory> e : _grids.entrySet())
      {
        TapModel model = e.getValue().model();
        float[] n = model.counts(), x = model.sumX(), y = model.sumY();
        out.writeUTF(e.getKey());
        out.writeInt(n.length);
        for (int i = 0; i < n.length; i++)
        {
          out.writeFloat(n[i]);
          out.writeFloat(x[i]);
          out.writeFloat(y[i]);
        }
      }
      return bytes.toByteArray();
    }
    catch (IOException e)
    {
      throw new IllegalStateException(e);
    }
  }

  /** Throws on anything malformed. */
  static TapStore fromBytes(byte[] bytes) throws IOException
  {
    DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
    if (in.readInt() != VERSION)
      throw new IOException("version");
    TapStore store =
      new TapStore(new LearningGate(in.readInt(), in.readInt(), in.readBoolean()));
    int grids = bounded(in.readInt(), MAX_GRIDS);
    for (int g = 0; g < grids; g++)
    {
      String signature = in.readUTF();
      int keys = bounded(in.readInt(), MAX_KEYS);
      float[] n = new float[keys], x = new float[keys], y = new float[keys];
      for (int i = 0; i < keys; i++)
      {
        n[i] = finite(in.readFloat());
        x[i] = finite(in.readFloat());
        y[i] = finite(in.readFloat());
        if (n[i] < 0f)
          throw new IOException("count");
      }
      store._grids.put(signature, new GridMemory(new TapModel(n, x, y)));
    }
    return store;
  }

  private static int bounded(int n, int max) throws IOException
  {
    if (n < 0 || n > max)
      throw new IOException("size");
    return n;
  }

  private static float finite(float f) throws IOException
  {
    if (Float.isNaN(f) || Float.isInfinite(f))
      throw new IOException("value");
    return f;
  }
}
