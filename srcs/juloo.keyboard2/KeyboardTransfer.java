package juloo.keyboard2;

import android.content.Context;
import android.util.AtomicFile;
import android.util.JsonReader;
import android.util.JsonToken;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;
import juloo.keyboard2.suggestions.PersonalDictionary;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** A transfer contains confirmed counts and optionally the portable settings.
    Only the receiver writes a local undo snapshot. */
final class KeyboardTransfer
{
  private static final String SETTINGS = "settings";
  private static final String WORDS = "words";
  private final Map<String, Integer> words = new TreeMap<>();
  final TransferSettings settings;

  static byte[] capture(Context ctx, boolean full) throws IOException, JSONException
  {
    Map<String, Integer> counts = PersonalDictionary.snapshot(ctx);
    if (!PersonalDictionary.valid_entries(counts))
      throw new IOException("Vocabulary unavailable");
    JSONObject data = new JSONObject().put("version", 1).put(WORDS, new JSONObject(counts));
    if (full)
      data.put(SETTINGS, TransferSettings.capture(ctx));
    byte[] bytes = data.toString().getBytes(StandardCharsets.UTF_8);
    if (bytes.length > KeyboardLink.MAX_BYTES)
      throw new IOException("Transfer too large");
    return bytes;
  }

  static KeyboardTransfer parse(Context ctx, byte[] bytes) throws IOException, JSONException
  {
    if (bytes.length > KeyboardLink.MAX_BYTES)
      throw new IOException("Transfer too large");
    try (JsonReader in = new JsonReader(new InputStreamReader(new ByteArrayInputStream(bytes),
        StandardCharsets.UTF_8.newDecoder())))
    {
      Object data = read(in, 0);
      if (!(data instanceof JSONObject) || in.peek() != JsonToken.END_DOCUMENT)
        throw new IOException("Invalid snapshot");
      return new KeyboardTransfer(ctx, (JSONObject)data);
    }
  }

  // Reject duplicate keys and excessive nesting before constructing any settings.
  private static Object read(JsonReader in, int depth) throws IOException, JSONException
  {
    if (depth > 7)
      throw new IOException("Nested data");
    switch (in.peek())
    {
      case BEGIN_OBJECT:
        in.beginObject();
        JSONObject obj = new JSONObject();
        while (in.hasNext())
        {
          String key = in.nextName();
          if (obj.has(key) || obj.length() >= 8192)
            throw new IOException("Invalid key");
          obj.put(key, read(in, depth + 1));
        }
        in.endObject();
        return obj;
      case BEGIN_ARRAY:
        in.beginArray();
        JSONArray array = new JSONArray();
        while (in.hasNext())
        {
          if (array.length() >= 8192)
            throw new IOException("Too many items");
          array.put(read(in, depth + 1));
        }
        in.endArray();
        return array;
      case NUMBER:
        double number = in.nextDouble();
        if ((int)number == number)
          return (int)number;
        return number;
      case STRING: return in.nextString();
      case BOOLEAN: return in.nextBoolean();
      default: throw new IOException("Unexpected field");
    }
  }

  private KeyboardTransfer(Context ctx, JSONObject data) throws IOException, JSONException
  {
    if (!Integer.valueOf(1).equals(data.get("version")) || data.length() != (data.has(SETTINGS) ? 3 : 2))
      throw new IOException("Unsupported snapshot");
    JSONObject counts = data.getJSONObject(WORDS);
    for (Iterator<String> it = counts.keys(); it.hasNext();)
    {
      String key = it.next();
      Object value = counts.get(key);
      if (!(value instanceof Integer))
        throw new IOException("Invalid frequency");
      words.put(key, (Integer)value);
    }
    if (!PersonalDictionary.valid_entries(words))
      throw new IOException("Invalid vocabulary");
    settings = data.has(SETTINGS) ? TransferSettings.parse(ctx, data.getJSONObject(SETTINGS)) : null;
  }

  private static AtomicFile backup(Context ctx)
  {
    return new AtomicFile(new File(ctx.getNoBackupFilesDir(), "before_transfer.json"));
  }

  static boolean has_backup(Context ctx)
  {
    return backup(ctx).getBaseFile().exists();
  }

  static KeyboardTransfer previous(Context ctx) throws IOException, JSONException
  {
    return parse(ctx, backup(ctx).readFully());
  }

  /** Verify that the current state can be restored before replacing the backup. */
  static void save_backup(Context ctx, byte[] bytes) throws IOException, JSONException
  {
    parse(ctx, bytes);
    AtomicFile file = backup(ctx);
    FileOutputStream out = file.startWrite();
    try
    {
      out.write(bytes);
      out.getFD().sync();
    }
    catch (IOException e)
    {
      file.failWrite(out);
      throw e;
    }
    file.finishWrite(out);
    if (!Arrays.equals(bytes, file.readFully()))
      throw new IOException("Backup verification failed");
  }

  boolean can_merge(Context ctx)
  {
    return PersonalDictionary.can_merge(ctx, words);
  }

  /** UI thread, after confirmation. A normal import merges counts, undo restores exactly. */
  boolean apply(Context ctx, boolean restore)
  {
    boolean ok = restore ? PersonalDictionary.replace(ctx, words) : PersonalDictionary.merge(ctx, words);
    if (ok && settings != null)
      settings.apply(ctx);
    return ok;
  }
}
