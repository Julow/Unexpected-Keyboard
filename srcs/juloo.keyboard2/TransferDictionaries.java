package juloo.keyboard2;

import android.content.Context;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import juloo.keyboard2.dict.Dictionaries;
import juloo.keyboard2.dict.SupportedDictionaries;

/** One big-endian length and the raw installed bytes per locale in sorted order.
    The catalog lists download sizes, so bound the uncompressed files separately. */
final class TransferDictionaries implements Closeable
{
  static final int MAX_BYTES = 64 * 1024 * 1024;
  static final int MAX_TOTAL_BYTES = 512 * 1024 * 1024;

  private final Map<String, File> files = new TreeMap<>();
  private Dictionaries target;
  private Set<String> pending = Collections.emptySet();
  private boolean closed;

  private static Set<String> ordered(Context ctx, Set<String> names) throws IOException
  {
    SupportedDictionaries catalog = SupportedDictionaries.get(ctx.getResources());
    for (String name : names)
      if (catalog.find(name) < 0)
        throw new IOException("Unknown dictionary");
    return new TreeSet<>(names);
  }

  private static int check_size(long size, int remaining) throws IOException
  {
    if (size <= 0 || size > MAX_BYTES || size > remaining)
      throw new IOException("Invalid dictionary size");
    return (int)size;
  }

  private static void copy(InputStream in, OutputStream out, int size, Runnable progress)
      throws IOException
  {
    byte[] buffer = new byte[32 * 1024];
    while (size > 0)
    {
      int n = in.read(buffer, 0, Math.min(buffer.length, size));
      if (n <= 0)
        throw new EOFException("Incomplete dictionary");
      out.write(buffer, 0, n);
      size -= n;
      progress.run();
    }
  }

  static void send(Context ctx, Set<String> names, OutputStream output, Runnable progress)
      throws IOException
  {
    Dictionaries dictionaries = Dictionaries.instance(ctx);
    if (!dictionaries.get_missing(names).isEmpty())
      throw new IOException("Dictionary no longer installed");
    DataOutputStream out = new DataOutputStream(output);
    int remaining = MAX_TOTAL_BYTES;
    for (String name : ordered(ctx, names))
      try (FileInputStream in = new FileInputStream(dictionaries.get_install_location(name)))
      {
        int size = check_size(in.getChannel().size(), remaining);
        remaining -= size;
        out.writeInt(size);
        copy(in, out, size, progress);
      }
  }

  static TransferDictionaries receive(Context ctx, Set<String> names, InputStream input,
      Runnable progress) throws IOException
  {
    TransferDictionaries staged = new TransferDictionaries();
    SupportedDictionaries catalog = SupportedDictionaries.get(ctx.getResources());
    DataInputStream in = new DataInputStream(input);
    int remaining = MAX_TOTAL_BYTES;
    try
    {
      for (String name : ordered(ctx, names))
      {
        int size = check_size(in.readInt(), remaining);
        remaining -= size;
        File file = File.createTempFile("dictionary-", null, ctx.getCacheDir());
        staged.files.put(name, file);
        MessageDigest digest = Utils.sha256();
        try (DigestOutputStream out = new DigestOutputStream(new FileOutputStream(file), digest))
        {
          copy(in, out, size, progress);
        }
        // Never pass unverified data to the native dictionary loader.
        if (!name.equals(catalog.find_by_checksum(digest)))
          throw new IOException("Dictionary checksum mismatch");
      }
      return staged;
    }
    catch (IOException | RuntimeException e)
    {
      staged.close();
      throw e;
    }
  }

  synchronized Set<String> additions(Context ctx)
  {
    return files.isEmpty() ? Collections.emptySet() : Dictionaries.instance(ctx).get_missing(files.keySet());
  }

  /** After approval, keep additions reversible until the settings are applied. */
  synchronized void install(Context ctx, Set<String> additions) throws IOException
  {
    if (closed || target != null)
      throw new IOException("Dictionary transfer finished");
    target = Dictionaries.instance(ctx);
    pending = target.install_missing(files, additions);
  }

  synchronized void commit()
  {
    pending = Collections.emptySet();
  }

  static void undo(Context ctx, Set<String> additions)
  {
    Dictionaries.instance(ctx).uninstall(additions);
  }

  @Override public synchronized void close()
  {
    if (closed)
      return;
    closed = true;
    try
    {
      if (!pending.isEmpty())
        target.uninstall(pending);
    }
    finally
    {
      for (File file : files.values())
        if (file.exists() && !file.delete())
          Logs.debug("Could not remove temporary dictionary");
      files.clear();
    }
  }
}
