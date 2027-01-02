package juloo.keyboard2;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.os.SystemClock;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** One transfer on a worker thread. Closing the link cancels pending I/O. */
@SuppressLint("MissingPermission") // The activity requests Bluetooth access before starting.
final class KeyboardLink implements Closeable
{
  static final int MAX_BYTES = 4 * 1024 * 1024;
  private static final UUID SERVICE = UUID.fromString("77d3f73a-f6d9-4679-bd23-ccc0ead57948");
  private static final int FRAME = 0x554B4201; // UKB, version 1
  private static final int APPLIED = 0x554B4101; // UKA, version 1

  private List<Closeable> _active = new ArrayList<>();
  private volatile BluetoothSocket _received;
  private volatile long _last_activity = SystemClock.elapsedRealtime();

  interface Attachments
  {
    void write(OutputStream out) throws IOException;
  }

  void progress() { _last_activity = SystemClock.elapsedRealtime(); }

  long idle_ms() { return SystemClock.elapsedRealtime() - _last_activity; }

  void send(BluetoothDevice peer, byte[] payload, Attachments files) throws IOException
  {
    require_paired(peer);
    BluetoothSocket socket = track(peer.createRfcommSocketToServiceRecord(SERVICE));
    socket.connect();
    require_paired(peer);
    send(socket.getInputStream(), socket.getOutputStream(), payload, files);
  }

  byte[] receive(BluetoothAdapter adapter) throws IOException
  {
    BluetoothSocket socket;
    try (BluetoothServerSocket listener = track(
        adapter.listenUsingRfcommWithServiceRecord("Unexpected Keyboard", SERVICE)))
    {
      socket = track(listener.accept());
    }
    // The sender can finish pairing while the receiver is already listening.
    require_paired(socket.getRemoteDevice());
    byte[] payload = receive(socket.getInputStream());
    _received = socket;
    return payload;
  }

  private static void require_paired(BluetoothDevice peer) throws IOException
  {
    if (peer.getBondState() != BluetoothDevice.BOND_BONDED)
      throw new IOException("Device is not paired");
  }

  BluetoothDevice peer()
  {
    return _received.getRemoteDevice();
  }

  InputStream attachments() throws IOException { return _received.getInputStream(); }

  /** Call only after the user has accepted and the data has been applied. */
  void acknowledge() throws IOException
  {
    acknowledge(_received.getOutputStream());
  }

  // Cancel sockets and release staged attachments even during a handoff.
  synchronized <T extends Closeable> T track(T resource) throws IOException
  {
    if (_active == null)
    {
      resource.close();
      throw new IOException("Transfer cancelled");
    }
    _active.add(resource);
    return resource;
  }

  @Override public void close()
  {
    List<Closeable> active;
    synchronized (this)
    {
      active = _active;
      _active = null;
    }
    if (active != null)
      for (Closeable resource : active)
        try { resource.close(); }
        catch (IOException ignored) {}
  }

  private static void check_size(int length) throws IOException
  {
    if (length <= 0 || length > MAX_BYTES)
      throw new IOException("Invalid transfer size");
  }

  static void send(InputStream input, OutputStream output, byte[] payload, Attachments files)
      throws IOException
  {
    check_size(payload.length);
    DataOutputStream out = new DataOutputStream(output);
    out.writeInt(FRAME);
    out.writeInt(payload.length);
    out.write(payload);
    out.flush();
    files.write(out);
    out.flush();
    if (new DataInputStream(input).readInt() != APPLIED)
      throw new IOException("Transfer not confirmed");
  }

  static byte[] receive(InputStream input) throws IOException
  {
    DataInputStream in = new DataInputStream(input);
    if (in.readInt() != FRAME)
      throw new IOException("Unsupported transfer format");
    int length = in.readInt();
    check_size(length);
    byte[] payload = new byte[length];
    in.readFully(payload);
    return payload;
  }

  static void acknowledge(OutputStream output) throws IOException
  {
    DataOutputStream out = new DataOutputStream(output);
    out.writeInt(APPLIED);
    out.flush();
  }
}
