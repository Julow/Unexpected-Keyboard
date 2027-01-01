package juloo.keyboard2;

import android.app.AlertDialog;
import android.app.Dialog;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.view.WindowManager;
import androidx.annotation.RequiresApi;

/** Quick settings tile that shows the keyboard, even when no text box is
    focused. */
@RequiresApi(24)
public class ShowKeyboardTileService extends TileService
{
  @Override
  public void onStartListening()
  {
    Tile tile = getQsTile();
    // Might happen if the tile is being removed.
    if (tile == null)
      return;
    tile.setState(Tile.STATE_INACTIVE);
    tile.updateTile();
  }

  @Override
  public void onClick()
  {
    boolean is_selected = is_selected_keyboard();
    // Showing a dialog is the only way to close the quick settings panel
    // without starting an activity.
    Dialog dialog = is_selected ? new Dialog(this) : not_selected_dialog();
    try
    {
      showDialog(dialog);
    }
    catch (WindowManager.BadTokenException _e)
    {
      // The panel has been closed in the meantime.
      return;
    }
    if (is_selected)
    {
      dialog.dismiss();
      Keyboard2.show_on_next_input();
    }
  }

  /** Whether this app is the keyboard selected in the system settings. It might
      not be running. */
  boolean is_selected_keyboard()
  {
    String ime = Settings.Secure.getString(getContentResolver(),
        Settings.Secure.DEFAULT_INPUT_METHOD);
    return ime != null && ime.startsWith(getPackageName() + "/");
  }

  /** A toast would not be shown on Android 13 and up because the app doesn't
      have the notification permission. */
  Dialog not_selected_dialog()
  {
    return new AlertDialog.Builder(this)
      .setMessage(R.string.tile_keyboard_not_selected)
      .setPositiveButton(android.R.string.ok, null)
      .create();
  }
}
