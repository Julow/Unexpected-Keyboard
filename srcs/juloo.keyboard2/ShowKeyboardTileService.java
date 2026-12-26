package juloo.keyboard2;

import android.annotation.TargetApi;
import android.app.Dialog;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.view.WindowManager;

/** Quick settings tile that shows the keyboard, even when no text box is
    focused. */
@TargetApi(24)
public class ShowKeyboardTileService extends TileService
{
  @Override
  public void onStartListening()
  {
    Tile tile = getQsTile();
    // Might happen if the tile is being removed.
    if (tile == null)
      return;
    tile.setState(Keyboard2.is_running() ?
        Tile.STATE_INACTIVE : Tile.STATE_UNAVAILABLE);
    tile.updateTile();
  }

  @Override
  public void onClick()
  {
    // Showing a dialog is the only way to close the quick settings panel
    // without starting an activity.
    Dialog dialog = new Dialog(this);
    try
    {
      showDialog(dialog);
      dialog.dismiss();
    }
    catch (WindowManager.BadTokenException _e)
    {
      // The panel has been closed in the meantime.
      return;
    }
    Keyboard2.show_on_next_input();
  }
}
