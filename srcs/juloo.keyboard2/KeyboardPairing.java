package juloo.keyboard2;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build.VERSION;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.content.ContextCompat;
import androidx.core.content.IntentCompat;
import java.util.HashSet;
import java.util.Set;

/** Sender device picker. The activity already has permission to connect. */
@SuppressLint("MissingPermission")
final class KeyboardPairing extends BroadcastReceiver
{
  interface Selected { void select(BluetoothDevice device); }

  private static final int REQUEST_SCAN = 172;
  private final Activity _activity;
  private final BluetoothAdapter _adapter;
  private final LinearLayout _list;
  private final Selected _callback;
  private final Set<BluetoothDevice> _shown = new HashSet<>();
  private Button _search;
  private BluetoothDevice _pending;
  private boolean _registered, _scanning, _settings, _closed;

  KeyboardPairing(Activity activity, BluetoothAdapter adapter, LinearLayout list, Selected callback)
  {
    _activity = activity;
    _adapter = adapter;
    _list = list;
    _callback = callback;
  }

  static String label(BluetoothDevice device)
  {
    String name = device.getName();
    String address = device.getAddress();
    if (name == null || name.trim().isEmpty())
      return address;
    return name.replace('\n', ' ').replace('\r', ' ') + "\n" + address;
  }

  void show()
  {
    if (_closed)
      return;
    _list.removeAllViews();
    _shown.clear();
    // Older Android versions require location access for in-app discovery.
    if (VERSION.SDK_INT >= 31)
      _search = button(_activity.getString(R.string.pairing_search), this::search);
    button(_activity.getString(R.string.pairing_settings), () -> {
      stop_search();
      _activity.startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
      _settings = true;
    });
    if (VERSION.SDK_INT >= 31 && !granted(Manifest.permission.BLUETOOTH_CONNECT))
      return;
    for (BluetoothDevice device : _adapter.getBondedDevices())
      add_device(device, true);
  }

  void resume()
  {
    if (_settings)
    {
      _settings = false;
      show();
    }
  }

  private Button button(String text, Runnable click)
  {
    Button button = new Button(_activity);
    button.setAllCaps(false);
    button.setText(text);
    button.setOnClickListener(v -> {
      if (_closed || _pending != null)
        return;
      try { click.run(); }
      catch (ActivityNotFoundException | SecurityException e) { failed(); }
    });
    _list.addView(button);
    return button;
  }

  private void add_device(BluetoothDevice device, boolean paired)
  {
    if (!_shown.add(device))
      return;
    int title = paired ? R.string.pairing_send : R.string.pairing_pair_send;
    button(_activity.getString(title, label(device)), () -> {
      stop_search();
      if (device.getBondState() == BluetoothDevice.BOND_BONDED)
        select(device);
      else if (!paired && device.createBond())
      {
        _pending = device;
        _list.removeAllViews();
        TextView status = new TextView(_activity);
        status.setText(_activity.getString(R.string.pairing_wait, label(device)));
        _list.addView(status);
      }
      else
        failed();
    });
  }

  private void select(BluetoothDevice device)
  {
    if (!_adapter.getBondedDevices().contains(device))
    {
      failed();
      return;
    }
    close();
    _callback.select(device);
  }

  private boolean granted(String permission)
  {
    return ContextCompat.checkSelfPermission(_activity, permission) == PackageManager.PERMISSION_GRANTED;
  }

  private void search()
  {
    if (VERSION.SDK_INT < 31)
      return;
    if (!granted(Manifest.permission.BLUETOOTH_SCAN))
    {
      _activity.requestPermissions(new String[] { Manifest.permission.BLUETOOTH_SCAN }, REQUEST_SCAN);
      return;
    }
    if (!_registered)
    {
      IntentFilter filter = new IntentFilter(BluetoothDevice.ACTION_FOUND);
      filter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
      filter.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
      // Bluetooth broadcasts come from a privileged process outside the app.
      ContextCompat.registerReceiver(_activity, this, filter, ContextCompat.RECEIVER_EXPORTED);
      _registered = true;
    }
    show();
    _scanning = _adapter.startDiscovery();
    if (_scanning)
    {
      _search.setText(R.string.pairing_searching);
      _search.setEnabled(false);
    }
    else
      failed();
  }

  void onRequestPermissionsResult(int code, int[] results)
  {
    if (_closed || code != REQUEST_SCAN)
      return;
    if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED)
      search();
    else
      failed();
  }

  @Override public void onReceive(Context context, Intent intent)
  {
    if (_closed || VERSION.SDK_INT < 31 || !granted(Manifest.permission.BLUETOOTH_CONNECT)
        || !granted(Manifest.permission.BLUETOOTH_SCAN))
      return;
    String action = intent.getAction();
    if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(action))
    {
      if (_scanning && !_adapter.isDiscovering())
      {
        _scanning = false;
        _search.setText(R.string.pairing_search);
        _search.setEnabled(true);
      }
      return;
    }
    BluetoothDevice device = IntentCompat.getParcelableExtra(
        intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
    if (device == null)
      return;
    if (BluetoothDevice.ACTION_FOUND.equals(action) && _scanning && _adapter.isDiscovering())
      add_device(device, device.getBondState() == BluetoothDevice.BOND_BONDED);
    else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action) && device.equals(_pending))
    {
      // Only a user-selected device can trigger sending. Recheck Android's state.
      int state = _pending.getBondState();
      if (state == BluetoothDevice.BOND_BONDED)
        select(_pending);
      else if (state == BluetoothDevice.BOND_NONE)
        failed();
    }
  }

  private void failed()
  {
    _pending = null;
    Toast.makeText(_activity, R.string.pairing_failed, Toast.LENGTH_LONG).show();
    show();
  }

  private void stop_search()
  {
    if (_scanning)
    {
      _scanning = false;
      try { _adapter.cancelDiscovery(); }
      catch (SecurityException ignored) {}
    }
  }

  void close()
  {
    _closed = true;
    stop_search();
    if (_registered)
    {
      _activity.unregisterReceiver(this);
      _registered = false;
    }
  }
}
