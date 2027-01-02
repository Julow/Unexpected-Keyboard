// Adapted from Termux Launcher (PickleHik3/termux-launcher, GPL-3.0),
// com.termux.app.terminal.inappkeyboard.touch and juloo.keyboard2.TapGeometry.
package juloo.keyboard2;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.UserManager;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Learns per-key tap bias and corrects plain taps. Main thread only.
 * File access runs on a worker, and only per-key aggregates are saved. */
public final class AdaptiveTaps
{
  private static final long SAVE_DELAY_MS = 1000;
  private static final ExecutorService IO = Executors.newSingleThreadExecutor();
  /** Bumped by [reset] so that every instance in the process drops its data. */
  private static int sGeneration = 0;

  private final Context _context;
  private final Handler _main = new Handler(Looper.getMainLooper());
  private final Runnable _save = this::save;
  private int _generation = sGeneration;
  private boolean _loading = false;
  private boolean _dirty = false;
  /** Null until loaded. */
  private TapStore _store = null;
  private TouchEngine _engine = null;
  private KeyboardData _grid = null;
  private float _rowHeight, _keyWidth;
  private TapGeometry _geometry = null;

  public AdaptiveTaps(Context context)
  {
    Context app = context.getApplicationContext();
    _context = app == null ? context : app;
    ready();
  }

  /** Records a plain tap and returns the key to send. [x] and [y] are pixels
   * from the grid's top-left corner, excluding margins. */
  public KeyboardData.Key resolve(KeyboardData grid, float rowHeight,
      float keyWidth, KeyboardData.Key raw, float x, float y, long down, long up)
  {
    if (grid == null || raw == null || !(rowHeight > 0f) || !(keyWidth > 0f)
        || !ready())
      return raw;
    if (_grid != grid || _rowHeight != rowHeight || _keyWidth != keyWidth)
    {
      _geometry = TapGeometry.of(grid, rowHeight, keyWidth);
      _grid = grid;
      _rowHeight = rowHeight;
      _keyWidth = keyWidth;
    }
    int rawIndex = _geometry.indexOf(raw);
    if (rawIndex < 0)
    {
      interrupt();
      return raw;
    }
    GridMemory memory = _store.grid(_geometry);
    float gx = x / keyWidth, gy = y / keyWidth;
    int index = _engine.resolve(memory, _geometry, rawIndex, gx, gy);
    _engine.onRelease(memory, _geometry,
        new Tap(rawIndex, index, gx, gy, down, up));
    _dirty = true;
    return _geometry.keys[index];
  }

  /** Makes the text typed so far final and schedules a save. */
  public void interrupt()
  {
    if (!ready())
      return;
    _engine.interrupt();
    _main.removeCallbacks(_save);
    if (_dirty)
      _main.postDelayed(_save, SAVE_DELAY_MS);
  }

  /** Forgets everything learned, in memory and on disk. */
  public void reset()
  {
    sGeneration++;
    ready();
    final Context context = _context;
    IO.execute(() -> file(context).delete());
  }

  private boolean ready()
  {
    if (_generation != sGeneration)
    {
      _generation = sGeneration;
      _main.removeCallbacks(_save);
      use(new TapStore());
    }
    if (_store != null)
      return true;
    if (_loading || !unlocked())
      return false;
    _loading = true;
    final int generation = _generation;
    IO.execute(() -> {
      final TapStore store = load(_context);
      _main.post(() -> {
        if (_store == null && generation == sGeneration)
          use(store);
      });
    });
    return false;
  }

  private void use(TapStore store)
  {
    _store = store;
    _engine = new TouchEngine(store.gate);
    _dirty = false;
  }

  private void save()
  {
    if (!ready() || !_dirty)
      return;
    _dirty = false;
    final byte[] data = _store.toBytes();
    final Context context = _context;
    IO.execute(() -> {
      AtomicFile file = file(context);
      FileOutputStream out = null;
      try
      {
        out = file.startWrite();
        out.write(data);
        file.finishWrite(out);
      }
      catch (IOException e)
      {
        if (out != null)
          file.failWrite(out);
      }
    });
  }

  /** The private files are unreadable before the first unlock after boot. */
  private boolean unlocked()
  {
    if (Build.VERSION.SDK_INT < 24)
      return true;
    UserManager um = (UserManager)_context.getSystemService(Context.USER_SERVICE);
    return um == null || um.isUserUnlocked();
  }

  private static TapStore load(Context context)
  {
    try
    {
      return TapStore.fromBytes(file(context).readFully());
    }
    catch (IOException | RuntimeException e)
    {
      return new TapStore();
    }
  }

  private static AtomicFile file(Context context)
  {
    return new AtomicFile(new File(context.getNoBackupFilesDir(), "adaptive_taps"));
  }
}
