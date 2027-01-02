package juloo.keyboard2;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build.VERSION;
import android.os.Bundle;
import android.os.Handler;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import org.json.JSONException;

/** Bluetooth is used only while this settings screen is open. */
@SuppressLint("MissingPermission") // Permissions are requested by the individual actions below.
public final class TransferActivity extends Activity
{
  private static final int CONNECT = 41;
  private static final int ENABLE = 42;
  private static final int VISIBLE = 43;
  private final Handler _handler = new Handler();
  private BluetoothAdapter _adapter;
  private KeyboardPairing _picker;
  private KeyboardLink _link;
  private LinearLayout _content;
  private boolean _receive, _full;

  @Override protected void onCreate(Bundle state)
  {
    super.onCreate(state);
    BluetoothManager manager = (BluetoothManager)getSystemService(BLUETOOTH_SERVICE);
    _adapter = manager == null ? null : manager.getAdapter();
    ScrollView scroll = new ScrollView(this);
    _content = new LinearLayout(this);
    _content.setOrientation(LinearLayout.VERTICAL);
    int pad = Math.round(20 * getResources().getDisplayMetrics().density);
    _content.setPadding(pad, pad, pad, pad);
    scroll.addView(_content);
    setContentView(scroll);
    home(0);
  }

  private void text(String message)
  {
    TextView view = new TextView(this);
    view.setText(message);
    view.setTextSize(16);
    view.setPadding(0, 12, 0, 24);
    _content.addView(view);
  }

  private void action(int label, Runnable task)
  {
    Button button = new Button(this);
    button.setText(label);
    button.setAllCaps(false);
    button.setOnClickListener(v -> {
      try { task.run(); }
      catch (ActivityNotFoundException | SecurityException e) { home(R.string.transfer_permission); }
    });
    _content.addView(button);
  }

  private void home(int status)
  {
    stop();
    _content.removeAllViews();
    if (status != 0)
      text(getString(status));
    if (_adapter == null)
      text(getString(R.string.transfer_unavailable));
    else
    {
      text(getString(R.string.transfer_intro));
      action(R.string.transfer_receive, () -> start(true, false));
      action(R.string.transfer_all, () -> start(false, true));
      action(R.string.transfer_words, () -> start(false, false));
      text(getString(R.string.transfer_detail));
    }
    if (KeyboardTransfer.has_backup(this))
      action(R.string.transfer_restore, this::restore);
    action(android.R.string.ok, this::finish);
  }

  private void start(boolean receive, boolean full)
  {
    _receive = receive;
    _full = full;
    if (VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
        != PackageManager.PERMISSION_GRANTED)
      requestPermissions(new String[]{ Manifest.permission.BLUETOOTH_CONNECT }, CONNECT);
    else if (!_adapter.isEnabled())
      startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), ENABLE);
    else if (receive)
      listen();
    else
    {
      _content.removeAllViews();
      text(getString(R.string.transfer_choose));
      LinearLayout list = new LinearLayout(this);
      list.setOrientation(LinearLayout.VERTICAL);
      _content.addView(list);
      _picker = new KeyboardPairing(this, _adapter, list, this::send);
      _picker.show();
      cancel();
    }
  }

  private void visible()
  {
    if (VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE)
        != PackageManager.PERMISSION_GRANTED)
      requestPermissions(new String[]{ Manifest.permission.BLUETOOTH_ADVERTISE }, VISIBLE);
    else
      startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
          .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120));
  }

  @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results)
  {
    super.onRequestPermissionsResult(code, permissions, results);
    try
    {
      if (_picker != null)
        _picker.onRequestPermissionsResult(code, results);
      else if (results.length == 0 || results[0] != PackageManager.PERMISSION_GRANTED)
        home(R.string.transfer_permission);
      else if (code == CONNECT)
        start(_receive, _full);
      else if (code == VISIBLE && _link != null)
        visible();
    }
    catch (ActivityNotFoundException | SecurityException e) { home(R.string.transfer_permission); }
  }

  @Override protected void onActivityResult(int request, int result, Intent data)
  {
    super.onActivityResult(request, result, data);
    if (request == ENABLE && result == RESULT_OK)
    {
      try { start(_receive, _full); }
      catch (SecurityException e) { home(R.string.transfer_permission); }
    }
  }

  @Override protected void onResume()
  {
    super.onResume();
    if (_picker != null)
      try { _picker.resume(); }
      catch (SecurityException e) { home(R.string.transfer_permission); }
  }

  private void cancel()
  {
    action(android.R.string.cancel, () -> home(0));
  }

  private void stop()
  {
    _handler.removeCallbacksAndMessages(null);
    if (_picker != null)
      _picker.close();
    _picker = null;
    if (_link != null)
      _link.close();
    _link = null;
  }

  @Override protected void onDestroy()
  {
    stop();
    super.onDestroy();
  }

  private interface Work
  {
    Runnable run(KeyboardLink link) throws IOException, JSONException;
  }

  /** Bluetooth, storage and parsing run off the UI thread. Late completions
      cannot affect a new session or an activity which has been closed. */
  private void work(int message, int error, Work task)
  {
    _content.removeAllViews();
    text(getString(message));
    if (_link == null)
    {
      _link = new KeyboardLink();
      _handler.postDelayed(() -> home(R.string.transfer_timeout), 180000);
    }
    KeyboardLink link = _link;
    new Thread(() -> {
      Runnable completion;
      try { completion = task.run(link); }
      catch (IOException | JSONException | SecurityException | IllegalStateException e)
      {
        completion = () -> home(error);
      }
      Runnable done = completion;
      runOnUiThread(() -> {
        if (_link == link && !isFinishing())
          done.run();
      });
    }).start();
  }

  private void send(BluetoothDevice peer)
  {
    _picker = null;
    try
    {
      byte[] payload = KeyboardTransfer.capture(this, _full);
      work(R.string.transfer_sending, R.string.transfer_failed, link -> {
        KeyboardTransfer.parse(this, payload);
        link.send(peer, payload);
        return () -> home(R.string.transfer_sent);
      });
      cancel();
    }
    catch (IOException | JSONException | SecurityException e) { home(R.string.transfer_invalid); }
  }

  private void listen()
  {
    work(R.string.transfer_waiting, R.string.transfer_failed, link -> {
      byte[] bytes = link.receive(_adapter);
      String sender = KeyboardPairing.label(link.peer());
      KeyboardTransfer incoming = KeyboardTransfer.parse(this, bytes);
      return () -> {
        _content.removeAllViews();
        text(getString(R.string.transfer_from, sender));
        text(getString(incoming.settings == null ? R.string.transfer_confirm_words
            : R.string.transfer_confirm_all));
        action(R.string.transfer_accept, () -> accept(incoming));
        cancel();
      };
    });
    action(R.string.transfer_visible, this::visible);
    cancel();
  }

  private void accept(KeyboardTransfer incoming)
  {
    try
    {
      if (!incoming.can_merge(this))
      {
        home(R.string.transfer_capacity);
        return;
      }
      byte[] previous = KeyboardTransfer.capture(this, incoming.settings != null);
      work(R.string.transfer_saving, R.string.transfer_backup_failed, link -> {
        KeyboardTransfer.save_backup(this, previous);
        return () -> apply(incoming, false);
      });
    }
    catch (IOException | JSONException | SecurityException e) { home(R.string.transfer_backup_failed); }
  }

  private void restore()
  {
    work(R.string.transfer_reading, R.string.transfer_invalid, link -> {
      KeyboardTransfer previous = KeyboardTransfer.previous(this);
      return () -> {
        _content.removeAllViews();
        text(getString(previous.settings == null ? R.string.transfer_undo_words
            : R.string.transfer_undo_all));
        action(R.string.transfer_restore, () -> apply(previous, true));
        cancel();
      };
    });
  }

  private void apply(KeyboardTransfer data, boolean restore)
  {
    try
    {
      if (!data.apply(this, restore))
      {
        home(R.string.transfer_capacity);
        return;
      }
      setResult(RESULT_OK);
      if (restore)
        home(R.string.transfer_restored);
      else
        work(R.string.transfer_received, R.string.transfer_ack_failed, link -> {
          link.acknowledge();
          return () -> home(R.string.transfer_received);
        });
    }
    catch (IllegalStateException | SecurityException e) { home(R.string.transfer_apply_failed); }
  }
}
