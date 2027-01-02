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
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.util.EnumSet;
import java.util.Set;
import juloo.keyboard2.dict.SupportedDictionaries;
import org.json.JSONException;

/** Bluetooth is used only while this settings screen is open. */
@SuppressLint("MissingPermission") // Permissions are requested by the individual actions below.
public final class TransferActivity extends Activity
{
  private static final int CONNECT = 41;
  private static final int ENABLE = 42;
  private static final int VISIBLE = 43;
  private static final int IDLE_TIMEOUT_MS = 180000;
  private final Handler _handler = new Handler();
  private BluetoothAdapter _adapter;
  private KeyboardPairing _picker;
  private KeyboardLink _link;
  private LinearLayout _content;
  private Set<TransferCategory> _sending;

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

  private Button action(int label, Runnable task)
  {
    Button button = new Button(this);
    button.setText(label);
    button.setAllCaps(false);
    button.setOnClickListener(v -> {
      try { task.run(); }
      catch (ActivityNotFoundException | SecurityException e) { home(R.string.transfer_permission); }
    });
    _content.addView(button);
    return button;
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
      action(R.string.transfer_receive, () -> start(null));
      action(R.string.transfer_all, () -> start(EnumSet.allOf(TransferCategory.class)));
      action(R.string.transfer_custom, this::choose);
      action(R.string.transfer_words, () -> start(EnumSet.of(TransferCategory.WORDS)));
      text(getString(R.string.transfer_detail));
    }
    if (KeyboardTransfer.has_backup(this))
      action(R.string.transfer_restore, this::restore);
    action(android.R.string.ok, this::finish);
  }

  private void choose()
  {
    _content.removeAllViews();
    text(getString(R.string.transfer_custom));
    Set<TransferCategory> selected = EnumSet.noneOf(TransferCategory.class);
    LinearLayout choices = new LinearLayout(this);
    choices.setOrientation(LinearLayout.VERTICAL);
    _content.addView(choices);
    Button next = action(R.string.transfer_next, () -> start(selected));
    next.setEnabled(false);
    for (TransferCategory group : TransferCategory.values())
    {
      CheckBox box = new CheckBox(this);
      box.setText(group.label);
      box.setOnCheckedChangeListener((v, checked) -> {
        if (checked)
          selected.add(group);
        else
          selected.remove(group);
        next.setEnabled(!selected.isEmpty());
      });
      choices.addView(box);
    }
    cancel();
  }

  private void start(Set<TransferCategory> sending)
  {
    _sending = sending;
    if (VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
        != PackageManager.PERMISSION_GRANTED)
      requestPermissions(new String[]{ Manifest.permission.BLUETOOTH_CONNECT }, CONNECT);
    else if (!_adapter.isEnabled())
      startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), ENABLE);
    else if (sending == null)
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
        start(_sending);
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
      try { start(_sending); }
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

  // Large dictionaries may need more than three minutes on a slow link.
  private void timeout(KeyboardLink link)
  {
    if (_link != link)
      return;
    long remaining = IDLE_TIMEOUT_MS - link.idle_ms();
    if (remaining <= 0)
      home(R.string.transfer_timeout);
    else
      _handler.postDelayed(() -> timeout(link), remaining);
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
      timeout(_link);
    }
    KeyboardLink link = _link;
    link.progress();
    new Thread(() -> {
      Runnable completion;
      try { completion = task.run(link); }
      catch (TransferSettings.LayoutMismatch e)
      {
        completion = () -> home(R.string.transfer_mismatch);
      }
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
      byte[] payload = KeyboardTransfer.capture(this, _sending);
      work(R.string.transfer_sending, R.string.transfer_failed, link -> {
        KeyboardTransfer data = KeyboardTransfer.parse(this, payload);
        link.send(peer, payload, out -> {
          if (!data.dictionaries.isEmpty())
            TransferDictionaries.send(this, data.dictionaries, out, link::progress);
        });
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
        link.progress();
        describe(incoming);
        text(getString(R.string.transfer_confirm));
        action(R.string.transfer_accept, () -> accept(incoming));
        cancel();
      };
    });
    action(R.string.transfer_visible, this::visible);
    cancel();
  }

  private void describe(KeyboardTransfer data)
  {
    StringBuilder summary = new StringBuilder();
    for (TransferCategory group : data.categories)
      summary.append("• ").append(getString(group.label)).append('\n');
    SupportedDictionaries catalog = SupportedDictionaries.get(getResources());
    for (String name : data.dictionaries)
      summary.append("    ").append(catalog.get_display_name(name)).append('\n');
    text(summary.toString().trim());
  }

  private void accept(KeyboardTransfer incoming)
  {
    // Do not store any attachments until the recipient has approved the list.
    work(incoming.dictionaries.isEmpty() ? R.string.transfer_reading_data : R.string.transfer_receiving_files,
        R.string.transfer_failed, link -> {
      TransferDictionaries files = link.track(TransferDictionaries.receive(this, incoming.dictionaries,
          link.attachments(), link::progress));
      return () -> save(incoming, files);
    });
    cancel();
  }

  private void save(KeyboardTransfer incoming, TransferDictionaries files)
  {
    try
    {
      if (!incoming.can_merge(this))
      {
        home(R.string.transfer_capacity);
        return;
      }
      Set<String> additions = files.additions(this);
      byte[] previous = incoming.before_import(this, additions);
      work(R.string.transfer_saving, R.string.transfer_backup_failed, link -> {
        KeyboardTransfer.save_backup(this, previous);
        if (!additions.isEmpty())
          files.install(this, additions);
        return () -> apply(incoming, files);
      });
    }
    catch (TransferSettings.LayoutMismatch e) { home(R.string.transfer_mismatch); }
    catch (IOException | JSONException | SecurityException e) { home(R.string.transfer_backup_failed); }
  }

  private void restore()
  {
    work(R.string.transfer_reading, R.string.transfer_invalid, link -> {
      KeyboardTransfer previous = KeyboardTransfer.previous(this);
      return () -> {
        _content.removeAllViews();
        describe(previous);
        text(getString(R.string.transfer_undo));
        action(R.string.transfer_restore, () -> apply(previous, null));
        cancel();
      };
    });
  }

  private void apply(KeyboardTransfer data, TransferDictionaries files)
  {
    try
    {
      if (!data.apply(this, files == null))
      {
        home(R.string.transfer_capacity);
        return;
      }
      setResult(RESULT_OK);
      if (files == null)
        home(R.string.transfer_restored);
      else
      {
        files.commit();
        work(R.string.transfer_received, R.string.transfer_ack_failed, link -> {
          link.acknowledge();
          return () -> home(R.string.transfer_received);
        });
      }
    }
    catch (TransferSettings.LayoutMismatch e) { home(R.string.transfer_mismatch); }
    catch (IOException | JSONException | IllegalStateException | SecurityException e)
    { home(R.string.transfer_apply_failed); }
  }
}
