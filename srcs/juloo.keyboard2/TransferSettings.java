package juloo.keyboard2;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.os.Build;
import android.preference.PreferenceManager;
import android.util.Xml;
import java.io.IOException;
import java.io.StringReader;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import juloo.keyboard2.dict.Dictionaries;
import juloo.keyboard2.dict.SupportedDictionaries;
import juloo.keyboard2.prefs.CustomExtraKeysPreference;
import juloo.keyboard2.prefs.ExtraKeysPreference;
import juloo.keyboard2.prefs.LayoutsPreference;
import juloo.keyboard2.prefs.LearningAppsPreference;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

/** Portable settings only. Validate the entire incoming snapshot before changing any store. */
final class TransferSettings
{
  private static final String ANDROID = "http://schemas.android.com/apk/res/android";
  private static final String PORTRAIT = "current_layout_portrait";
  private static final String LANDSCAPE = "current_layout_landscape";
  private static final String CLIPBOARD_ENABLED = "clipboard_history_enabled";
  private static final String DICTIONARIES = "dictionaries";
  private static final String PREFERENCES = "preferences";

  private final Map<String, Object> values = new HashMap<>();
  private final Map<String, String> dictionaries = new HashMap<>();
  private final Set<String> exclusions;

  static JSONObject capture(Context ctx) throws IOException, JSONException
  {
    SharedPreferences ui = PreferenceManager.getDefaultSharedPreferences(ctx);
    SharedPreferences keyboard = DirectBootAwarePreferences.get_shared_preferences(ctx);
    SharedPreferences learning = LearningAppsPreference.prefs(ctx);
    check(learning != null);
    JSONObject prefs = new JSONObject();
    scalars(ctx.getResources(), prefs, ui.getAll(), null);
    JSONArray layouts = new JSONArray(ui.getString(LayoutsPreference.KEY, "[\"system\"]"));
    prefs.put(LayoutsPreference.KEY, layouts);
    for (String key : new String[]{ ExtraKeysPreference.KEY, CustomExtraKeysPreference.KEY })
      prefs.put(key, new JSONArray(ui.getString(key, "[]")));
    prefs.put(CLIPBOARD_ENABLED, keyboard.getBoolean(CLIPBOARD_ENABLED, false));
    for (String key : new String[]{ PORTRAIT, LANDSCAPE })
    {
      int index = keyboard.getInt(key, 0);
      prefs.put(key, index >= 0 && index < layouts.length() ? index : 0);
    }
    JSONObject dicts = new JSONObject();
    for (Map.Entry<String, ?> entry : Dictionaries.preferences(ctx).getAll().entrySet())
    {
      String key = entry.getKey();
      // Removing a layout can leave a stale dictionary selection behind.
      if (key.startsWith(Dictionaries.SELECTION) && valid_index(key, '-', layouts.length()))
        dicts.put(key, entry.getValue());
    }
    return new JSONObject().put(PREFERENCES, prefs)
      .put(LearningAppsPreference.KEY, new JSONArray(
            learning.getStringSet(LearningAppsPreference.KEY, Collections.emptySet())))
      .put(DICTIONARIES, dicts);
  }

  static TransferSettings parse(Context ctx, JSONObject json) throws IOException, JSONException
  {
    try { return new TransferSettings(ctx.getResources(), json); }
    catch (RuntimeException e) { throw new IOException("Invalid keyboard settings", e); }
  }

  private TransferSettings(Resources res, JSONObject json) throws IOException, JSONException
  {
    check(json.length() == 3);
    JSONObject prefs = json.getJSONObject(PREFERENCES);
    scalars(res, prefs, null, values);
    check(prefs.get(CLIPBOARD_ENABLED) instanceof Boolean);
    values.put(CLIPBOARD_ENABLED, prefs.get(CLIPBOARD_ENABLED));
    JSONArray layouts = prefs.getJSONArray(LayoutsPreference.KEY);
    int count = layouts.length();
    check(count > 0 && count <= 256);
    for (int i = 0; i < count; i++)
      validate_layout(res, layouts.get(i));
    values.put(LayoutsPreference.KEY, layouts.toString());
    JSONArray extras = prefs.getJSONArray(ExtraKeysPreference.KEY);
    Set<String> known = new HashSet<>(Arrays.asList(ExtraKeysPreference.extra_keys));
    for (int i = 0; i < extras.length(); i++)
    {
      JSONArray pair = extras.getJSONArray(i);
      check(pair.length() == 2 && known.remove(pair.get(0)) && pair.get(1) instanceof Boolean);
    }
    values.put(ExtraKeysPreference.KEY, extras.toString());
    JSONArray custom = prefs.getJSONArray(CustomExtraKeysPreference.KEY);
    check(custom.length() <= 1024);
    for (int i = 0; i < custom.length(); i++)
    {
      Object key = custom.get(i);
      check(key instanceof String && !((String)key).isEmpty() && ((String)key).length() <= 4096);
      KeyValue.getKeyByName((String)key);
    }
    values.put(CustomExtraKeysPreference.KEY, custom.toString());
    for (String key : new String[]{ PORTRAIT, LANDSCAPE })
    {
      Object index = prefs.get(key);
      check(index instanceof Integer && (int)index >= 0 && (int)index < count);
      values.put(key, index);
    }
    for (Iterator<String> it = prefs.keys(); it.hasNext();)
      check(values.containsKey(it.next()));
    exclusions = packages(json.getJSONArray(LearningAppsPreference.KEY));
    JSONObject dicts = json.getJSONObject(DICTIONARIES);
    SupportedDictionaries supported = SupportedDictionaries.get(res);
    for (Iterator<String> it = dicts.keys(); it.hasNext();)
    {
      String key = it.next();
      Object name = dicts.get(key);
      check(key.startsWith(Dictionaries.SELECTION) && valid_index(key, '-', count)
          && key.substring(Dictionaries.SELECTION.length(), key.lastIndexOf('-')).matches("[a-zA-Z0-9_-]{0,128}")
          && name instanceof String && supported.find((String)name) >= 0);
      dictionaries.put(key, (String)name);
    }
  }

  /** The settings screen owns the list choices, slider ranges and preference types.
      Omitted scalar values revert to the target app's defaults. */
  private static void scalars(Resources res, JSONObject prefs, Map<String, ?> source,
      Map<String, Object> target) throws IOException, JSONException
  {
    try (XmlResourceParser xml = res.getXml(R.xml.settings))
    {
      while (xml.next() != XmlPullParser.END_DOCUMENT)
      {
        if (xml.getEventType() != XmlPullParser.START_TAG)
          continue;
        String key = xml.getAttributeValue(ANDROID, "key");
        if (key == null)
          continue;
        String type = xml.getName();
        if (!type.equals("CheckBoxPreference") && !type.equals("ListPreference")
            && !type.equals("juloo.keyboard2.prefs.IntSlideBarPreference")
            && !type.equals("juloo.keyboard2.prefs.SlideBarPreference"))
          continue;
        if (source != null)
        {
          prefs.put(key, source.get(key));
          continue;
        }
        Object value = prefs.opt(key);
        if (value != null)
        {
          if (type.equals("CheckBoxPreference"))
            check(value instanceof Boolean);
          else if (type.equals("ListPreference"))
          {
            int id = xml.getAttributeResourceValue(ANDROID, "entryValues", 0);
            check(Arrays.asList(res.getStringArray(id)).contains(value));
          }
          else
          {
            check(value instanceof Number);
            double number = ((Number)value).doubleValue();
            check(number >= Double.parseDouble(xml.getAttributeValue(null, "min"))
                && number <= Double.parseDouble(xml.getAttributeValue(null, "max")));
            if (type.endsWith(".IntSlideBarPreference"))
              check(value instanceof Integer);
            else
              value = (float)number;
          }
        }
        target.put(key, value);
      }
    }
    catch (XmlPullParserException e) { throw new IOException(e); }
  }

  private static void validate_layout(Resources res, Object layout) throws IOException, JSONException
  {
    if (layout instanceof String)
    {
      check(layout.equals("system") || LayoutsPreference.layout_id_of_name(res, (String)layout) > 0);
      return;
    }
    check(layout instanceof JSONObject);
    JSONObject item = (JSONObject)layout;
    if ("system".equals(item.get("kind")))
    {
      check(item.length() == 1);
      return;
    }
    check("custom".equals(item.get("kind")) && item.length() == 2 && item.get("xml") instanceof String);
    String xml = item.getString("xml");
    check(xml.length() <= 262144 && !xml.contains("<!DOCTYPE"));
    KeyboardData data;
    try
    {
      XmlPullParser parser = Xml.newPullParser();
      parser.setInput(new StringReader(xml));
      data = KeyboardData.parse_keyboard(parser);
      // The layout editor stops at the closing tag. A transfer must be one complete document.
      check(parser.getEventType() == XmlPullParser.END_TAG && "keyboard".equals(parser.getName()));
      while (parser.next() != XmlPullParser.END_DOCUMENT)
        check(parser.getEventType() == XmlPullParser.TEXT && parser.isWhitespace());
    }
    catch (Exception e) { throw new IOException("Invalid layout", e); }
    check(data.keysWidth <= 1024 && data.keysHeight > 0 && data.keysHeight <= 128);
    boolean populated = false;
    for (KeyboardData.Row row : data.rows)
    {
      check(row.keysWidth >= 0 && row.keysWidth <= 1024 && row.keys.size() <= 256);
      populated |= row.keysWidth > 0;
    }
    check(populated);
  }

  private static boolean valid_index(String entry, char separator, int count)
  {
    int pos = entry.lastIndexOf(separator);
    if (pos < 0)
      return false;
    String index = entry.substring(pos + 1);
    return index.matches("0|[1-9][0-9]{0,2}") && Integer.parseInt(index) < count;
  }

  private static Set<String> packages(JSONArray items)
      throws IOException, JSONException
  {
    Set<String> result = new HashSet<>();
    for (int i = 0; i < items.length(); i++)
    {
      Object item = items.get(i);
      check(item instanceof String && result.add((String)item));
      String pkg = (String)item;
      check(pkg.matches("[A-Za-z0-9_.]{1,255}"));
    }
    return result;
  }

  private static void check(boolean valid) throws IOException
  {
    if (!valid)
      throw new IOException("Invalid keyboard settings");
  }

  void apply(Context ctx)
  {
    SharedPreferences learning = LearningAppsPreference.prefs(ctx);
    if (learning == null)
      throw new IllegalStateException("Unlock required");
    learning.edit().putStringSet(LearningAppsPreference.KEY, exclusions).apply();
    SharedPreferences dicts = Dictionaries.preferences(ctx);
    SharedPreferences.Editor edit = dicts.edit();
    for (String key : dicts.getAll().keySet())
      if (key.startsWith(Dictionaries.SELECTION))
        edit.remove(key);
    DirectBootAwarePreferences.put_entries(edit, dictionaries);
    edit.apply();

    // Notify Keyboard2 only after all of the private stores are ready, including
    // when the only changes are exclusions or dictionary selections.
    SharedPreferences ui = PreferenceManager.getDefaultSharedPreferences(ctx);
    edit = ui.edit();
    DirectBootAwarePreferences.put_entries(edit, values);
    SharedPreferences keyboard = ui;
    if (Build.VERSION.SDK_INT >= 24)
    {
      // The IME owns the current positions. A later SettingsActivity.onStop()
      // must not copy stale positions back over a new keyboard selection.
      edit.remove(PORTRAIT).remove(LANDSCAPE).remove(CLIPBOARD_ENABLED).apply();
      keyboard = DirectBootAwarePreferences.get_protected_prefs(ctx);
      edit = keyboard.edit();
      DirectBootAwarePreferences.put_entries(edit, values);
    }
    edit.putInt("settings_revision", keyboard.getInt("settings_revision", 0) + 1).apply();
  }
}
