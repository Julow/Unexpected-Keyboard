package juloo.keyboard2;

import android.app.AlertDialog;
import android.content.res.Resources;
import android.graphics.Insets;
import android.inputmethodservice.InputMethodService;
import android.os.Build.VERSION;
import android.os.IBinder;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

public final class Utils
{
  /** Shared by the manual app picker and portable app preferences. */
  public static boolean valid_package_name(String name)
  {
    return name.matches("[A-Za-z0-9_.]{1,255}");
  }

  /** Turn the first letter of a string uppercase. */
  public static String capitalize_string(String s)
  {
    if (s.length() < 1)
      return s;
    // Make sure not to cut a code point in half
    int i = s.offsetByCodePoints(0, 1);
    return s.substring(0, i).toUpperCase(Locale.getDefault()) + s.substring(i);
  }

  /** Like [dialog.show()] but properly configure layout params when called
      from an IME. [token] is the input view's [getWindowToken()]. */
  public static void show_dialog_on_ime(AlertDialog dialog,
      InputMethodService ims)
  {
    show_dialog_on_ime(dialog,
        ims.getWindow().getWindow().getDecorView().getWindowToken());
  }

  public static void show_dialog_on_ime(AlertDialog dialog, IBinder token)
  {
    Window win = dialog.getWindow();
    WindowManager.LayoutParams lp = win.getAttributes();
    lp.token = token;
    lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG;
    win.setAttributes(lp);
    win.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
    dialog.show();
  }

  public static String read_all_utf8(InputStream inp) throws Exception
  {
    return new String(read_all_bytes(inp), "UTF-8");
  }

  public static MessageDigest sha256() throws IOException
  {
    try { return MessageDigest.getInstance("SHA-256"); }
    catch (NoSuchAlgorithmException e) { throw new IOException(e); }
  }

  /** Read all bytes of [inp] then close it. */
  public static byte[] read_all_bytes(InputStream inp) throws IOException
  {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try
    {
      byte[] buff = new byte[128000];
      int l;
      while ((l = inp.read(buff)) != -1)
        out.write(buff, 0, l);
    }
    finally { inp.close(); }
    return out.toByteArray();
  }
}
