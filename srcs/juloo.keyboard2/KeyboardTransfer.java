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
import java.util.Collections;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import juloo.keyboard2.dict.Dictionaries;
import juloo.keyboard2.dict.SupportedDictionaries;
import juloo.keyboard2.suggestions.PersonalDictionary;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The same selected groups are used for the transfer and its local undo snapshot.
    Dictionary files follow the metadata frame and never enter the JSON. */
final class KeyboardTransfer
{
  private static final String SETTINGS = "settings";
  private static final String WORDS = "words";
  private static final String FILES = "dictionaries";
  private static final String CATEGORIES = "categories";
  private final Map<String, Integer> words = new TreeMap<>();
  final Set<TransferCategory> categories = EnumSet.noneOf(TransferCategory.class);
  final Set<String> dictionaries = new TreeSet<>();
  final TransferSettings settings;

  private static boolean has_settings(Set<TransferCategory> groups)
  {
    for (TransferCategory group : groups)
      if (group != TransferCategory.WORDS && group != TransferCategory.DICTIONARIES)
        return true;
    return false;
  }

  static byte[] capture(Context ctx, Set<TransferCategory> groups) throws IOException, JSONException
  {
    Set<String> files = groups.contains(TransferCategory.DICTIONARIES) ?
      Dictionaries.instance(ctx).get_installed() : Collections.emptySet();
    return capture(ctx, groups, files);
  }

  /** For undo, record only the files which did not already exist. */
  byte[] before_import(Context ctx, Set<String> additions) throws IOException, JSONException
  {
    if (settings != null)
      settings.check_layouts(ctx, categories);
    return capture(ctx, categories, additions);
  }

  private static byte[] capture(Context ctx, Set<TransferCategory> groups, Set<String> files)
      throws IOException, JSONException
  {
    if (groups.isEmpty())
      throw new IOException("Empty selection");
    JSONArray names = new JSONArray();
    for (TransferCategory group : groups)
      names.put(group.name());
    JSONObject data = new JSONObject().put("version", 2).put(CATEGORIES, names);
    if (groups.contains(TransferCategory.WORDS))
    {
      Map<String, Integer> counts = PersonalDictionary.snapshot(ctx);
      if (!PersonalDictionary.valid_entries(counts))
        throw new IOException("Vocabulary unavailable");
      data.put(WORDS, new JSONObject(counts));
    }
    if (has_settings(groups))
      data.put(SETTINGS, TransferSettings.capture(ctx, groups));
    if (groups.contains(TransferCategory.DICTIONARIES))
      data.put(FILES, new JSONArray(files));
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
    int fields = 1;
    Object version = data.get("version");
    if (Integer.valueOf(1).equals(version))
    {
      // Original backups predate both the category picker and dictionary files.
      if (data.has(SETTINGS))
        categories.addAll(EnumSet.complementOf(EnumSet.of(TransferCategory.DICTIONARIES)));
      else
        categories.add(TransferCategory.WORDS);
    }
    else if (Integer.valueOf(2).equals(version))
    {
      fields++;
      JSONArray names = data.getJSONArray(CATEGORIES);
      for (int i = 0; i < names.length(); i++)
        try
        {
          if (!categories.add(TransferCategory.valueOf(names.getString(i))))
            throw new IOException("Duplicate category");
        }
        catch (IllegalArgumentException e) { throw new IOException("Unsupported category", e); }
    }
    if (categories.isEmpty())
      throw new IOException("Unsupported snapshot");
    if (categories.contains(TransferCategory.WORDS))
    {
      fields++;
      read_words(data.getJSONObject(WORDS));
    }
    if (categories.contains(TransferCategory.DICTIONARIES))
    {
      fields++;
      JSONArray files = data.getJSONArray(FILES);
      SupportedDictionaries supported = SupportedDictionaries.get(ctx.getResources());
      for (int i = 0; i < files.length(); i++)
      {
        Object name = files.get(i);
        if (!(name instanceof String) || supported.find((String)name) < 0 ||
            !dictionaries.add((String)name))
          throw new IOException("Invalid dictionary");
      }
    }
    settings = has_settings(categories) ?
      TransferSettings.parse(ctx, data.getJSONObject(SETTINGS), categories) : null;
    if (data.length() != fields + (settings == null ? 0 : 1))
      throw new IOException("Unexpected field");
  }

  private void read_words(JSONObject counts) throws JSONException, IOException
  {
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
    return !categories.contains(TransferCategory.WORDS) || PersonalDictionary.can_merge(ctx, words);
  }

  /** UI thread, after confirmation. A normal import merges counts, undo restores exactly. */
  boolean apply(Context ctx, boolean restore) throws IOException, JSONException
  {
    if (settings != null)
      settings.check_layouts(ctx, categories);
    if (categories.contains(TransferCategory.WORDS) &&
        !(restore ? PersonalDictionary.replace(ctx, words) : PersonalDictionary.merge(ctx, words)))
      return false;
    if (restore && !dictionaries.isEmpty())
      TransferDictionaries.undo(ctx, dictionaries);
    if (settings != null)
      settings.apply(ctx);
    else if (!dictionaries.isEmpty())
      TransferSettings.refresh_keyboard(ctx, Collections.emptyMap());
    return true;
  }
}
