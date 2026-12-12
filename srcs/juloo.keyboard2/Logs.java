package juloo.keyboard2;

import android.content.Context;
import android.os.Build.VERSION;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Log;
import android.util.LogPrinter;
import android.view.inputmethod.EditorInfo;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class Logs
{
  static final String TAG = "juloo.keyboard2";

  static LogPrinter _debug_logs = null;

  public static void set_debug_logs(boolean d)
  {
    _debug_logs = d ? new LogPrinter(Log.DEBUG, TAG) : null;
  }

  public static void debug_startup_input_view(EditorInfo info, Config conf)
  {
    if (_debug_logs == null)
      return;
    info.dump(_debug_logs, "");
    if (info.extras != null)
      _debug_logs.println("extras: "+info.extras.toString());
    _debug_logs.println("class: "+(info.inputType & InputType.TYPE_MASK_CLASS));
    _debug_logs.println("flags: "+(info.inputType & InputType.TYPE_MASK_FLAGS));
    _debug_logs.println("variation: "+(info.inputType & InputType.TYPE_MASK_VARIATION));
  }

  public static void debug_config_migration(int from_version, int to_version)
  {
    debug("Migrating config version from " + from_version + " to " + to_version);
  }

  public static void debug(String s)
  {
    if (_debug_logs != null)
      _debug_logs.println(s);
  }

  public static void exn(String msg, Exception e)
  {
    Log.e(TAG, msg, e);
    persist(msg + "\n" + Log.getStackTraceString(e));
  }

  public static void trace()
  {
    if (_debug_logs != null)
      _debug_logs.println(Log.getStackTraceString(new Exception()));
  }

  /* Persistent log, kept on the device to investigate freezes and crashes
     that happen away from a computer. Shared from the settings. */

  static final String LOG_FILE = "debug.log";
  /** When the log is bigger, it is moved to [LOG_FILE].1 and a new one is
      started. */
  static final long MAX_LOG_SIZE = 128 * 1024;
  /** The main thread is considered frozen after this long. */
  static final long FREEZE_THRESHOLD_MS = 1500;
  static final long WATCHDOG_INTERVAL_MS = 500;

  static File _log_dir = null;

  /** Start writing the persistent log and recording crashes. */
  public static void init(Context ctx)
  {
    // Device protected storage is available before the device is unlocked.
    if (VERSION.SDK_INT >= 24)
      ctx = ctx.createDeviceProtectedStorageContext();
    _log_dir = ctx.getFilesDir();
    final Thread.UncaughtExceptionHandler prev =
      Thread.getDefaultUncaughtExceptionHandler();
    Thread.setDefaultUncaughtExceptionHandler(
        new Thread.UncaughtExceptionHandler()
        {
          @Override
          public void uncaughtException(Thread t, Throwable e)
          {
            persist("CRASH in thread " + t.getName() + "\n"
                + Log.getStackTraceString(e));
            if (prev != null)
              prev.uncaughtException(t, e);
          }
        });
    String version = "?";
    try
    {
      version = ctx.getPackageManager()
        .getPackageInfo(ctx.getPackageName(), 0).versionName;
    }
    catch (Exception _e) {}
    persist("Keyboard service started (version " + version + ", Android "
        + VERSION.SDK_INT + ")");
  }

  /** Write a line to the persistent log and to logcat. */
  public static void persist(String msg)
  {
    Log.i(TAG, msg);
    if (_log_dir == null)
      return;
    String line = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
      .format(new Date()) + " " + msg + "\n";
    synchronized (Logs.class)
    {
      try
      {
        File f = new File(_log_dir, LOG_FILE);
        if (f.length() > MAX_LOG_SIZE)
          f.renameTo(new File(_log_dir, LOG_FILE + ".1"));
        Writer w = new OutputStreamWriter(new FileOutputStream(f, true), "UTF-8");
        try { w.write(line); }
        finally { w.close(); }
      }
      catch (Exception e) { Log.e(TAG, "Writing the debug log failed", e); }
    }
  }

  /** The persistent log, older part first. */
  public static String read_persistent_log(Context ctx)
  {
    if (VERSION.SDK_INT >= 24)
      ctx = ctx.createDeviceProtectedStorageContext();
    File dir = ctx.getFilesDir();
    synchronized (Logs.class)
    {
      return read_file(new File(dir, LOG_FILE + ".1"))
        + read_file(new File(dir, LOG_FILE));
    }
  }

  public static void clear_persistent_log(Context ctx)
  {
    if (VERSION.SDK_INT >= 24)
      ctx = ctx.createDeviceProtectedStorageContext();
    File dir = ctx.getFilesDir();
    synchronized (Logs.class)
    {
      new File(dir, LOG_FILE + ".1").delete();
      new File(dir, LOG_FILE).delete();
    }
  }

  static String read_file(File f)
  {
    if (!f.exists())
      return "";
    try
    {
      FileInputStream in = new FileInputStream(f);
      try
      {
        byte[] buf = new byte[(int)f.length()];
        int n = 0, r;
        while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0)
          n += r;
        return new String(buf, 0, n, "UTF-8");
      }
      finally { in.close(); }
    }
    catch (IOException e) { return "(Reading " + f.getName() + " failed: " + e + ")\n"; }
  }

  /* Freeze watchdog: while the keyboard is shown, a background thread checks
     that the main thread keeps answering. When it doesn't, the main thread's
     stack is written to the persistent log, showing where it is stuck. */

  static Thread _watchdog = null;
  static volatile long _last_pong = 0;

  public static synchronized void start_watchdog()
  {
    if (_watchdog != null)
      return;
    final Handler main = new Handler(Looper.getMainLooper());
    final Runnable pong = new Runnable()
    {
      public void run() { _last_pong = SystemClock.uptimeMillis(); }
    };
    _last_pong = SystemClock.uptimeMillis();
    _watchdog = new Thread("keyboard-watchdog")
    {
      @Override
      public void run()
      {
        boolean frozen = false;
        long frozen_since = 0;
        try
        {
          while (!isInterrupted())
          {
            main.post(pong);
            Thread.sleep(WATCHDOG_INTERVAL_MS);
            long late = SystemClock.uptimeMillis() - _last_pong;
            if (late > FREEZE_THRESHOLD_MS + WATCHDOG_INTERVAL_MS)
            {
              if (!frozen)
              {
                frozen = true;
                frozen_since = _last_pong;
                persist("FREEZE: main thread not responding for " + late
                    + "ms\n" + stack_of(Looper.getMainLooper().getThread()));
              }
            }
            else if (frozen)
            {
              frozen = false;
              persist("Main thread responding again after "
                  + (_last_pong - frozen_since) + "ms");
            }
          }
        }
        catch (InterruptedException _e) {}
      }
    };
    _watchdog.setDaemon(true);
    _watchdog.start();
  }

  public static synchronized void stop_watchdog()
  {
    if (_watchdog == null)
      return;
    _watchdog.interrupt();
    _watchdog = null;
  }

  static String stack_of(Thread t)
  {
    StringBuilder b = new StringBuilder();
    for (StackTraceElement e : t.getStackTrace())
      b.append("    at ").append(e).append('\n');
    return b.toString();
  }
}
