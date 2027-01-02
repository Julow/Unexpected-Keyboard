package juloo.keyboard2;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.os.Build;
import android.preference.PreferenceManager;
import android.util.Base64;
import android.util.Xml;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import juloo.keyboard2.dict.Dictionaries;
import juloo.keyboard2.dict.SupportedDictionaries;
import juloo.keyboard2.prefs.CustomExtraKeysPreference;
import juloo.keyboard2.prefs.ExtraKeysPreference;
import juloo.keyboard2.prefs.LayoutGroupsPreference;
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
  private static final String[] POSITIONS = { PORTRAIT, LANDSCAPE };
  private static final String CLIPBOARD_ENABLED = "clipboard_history_enabled";
  private static final String APP_LAYOUTS_ENABLED = "app_layouts_enabled";
  private static final String SELECTIONS = "layout_selections";
  private static final String DICTIONARIES = "dictionaries";
  private static final String PREFERENCES = "preferences";
  private static final String LAYOUT_ID = "layout_id";

  static final class LayoutMismatch extends IOException {}

  private final Map<String, Object> values = new HashMap<>();
  // An absent section leaves the target untouched. An empty one clears it.
  private final Map<String, String> dictionaries;
  private final Set<String> selections;
  private final Set<String> exclusions;
  private String ordered_layouts;

  /** Full backups made before per-app layouts have neither app section. */
  static Set<TransferCategory> legacy_categories(JSONObject json)
  {
    Set<TransferCategory> groups = EnumSet.of(TransferCategory.SETTINGS, TransferCategory.LAYOUTS,
        TransferCategory.EXCLUSIONS, TransferCategory.DICTIONARY_CHOICES);
    if (json.has(SELECTIONS))
    {
      groups.add(TransferCategory.APP_RULES);
      groups.add(TransferCategory.APP_SELECTIONS);
    }
    return groups;
  }

  static JSONObject capture(Context ctx, Set<TransferCategory> categories)
      throws IOException, JSONException
  {
    SharedPreferences ui = PreferenceManager.getDefaultSharedPreferences(ctx);
    boolean include_layouts = categories.contains(TransferCategory.LAYOUTS);
    boolean include_settings = categories.contains(TransferCategory.SETTINGS);
    SharedPreferences keyboard = include_layouts || include_settings
        ? DirectBootAwarePreferences.get_shared_preferences(ctx) : null;
    JSONObject prefs = new JSONObject();
    JSONObject json = new JSONObject().put(PREFERENCES, prefs);
    if (include_settings)
    {
      scalars(ctx.getResources(), prefs, ui.getAll(), null);
      // An absent toggle identifies settings from a build without per-app layouts.
      if (!prefs.has(APP_LAYOUTS_ENABLED))
        prefs.put(APP_LAYOUTS_ENABLED, false);
      for (String key : new String[]{ ExtraKeysPreference.KEY, CustomExtraKeysPreference.KEY })
        prefs.put(key, new JSONArray(ui.getString(key, "[]")));
      prefs.put(CLIPBOARD_ENABLED, keyboard.getBoolean(CLIPBOARD_ENABLED, false));
    }
    if (include_layouts || indexed(categories))
    {
      JSONArray layouts = current_layouts(ctx);
      if (include_layouts)
      {
        prefs.put(LayoutsPreference.KEY, layouts);
        for (String key : POSITIONS)
        {
          int index = keyboard.getInt(key, 0);
          prefs.put(key, index >= 0 && index < layouts.length() ? index : 0);
        }
      }
      else
        json.put(LAYOUT_ID, layout_id(layouts));
      if (categories.contains(TransferCategory.DICTIONARY_CHOICES))
      {
        SharedPreferences choices = Dictionaries.preferences(ctx);
        JSONObject dicts = new JSONObject();
        // Removing a layout can leave a stale dictionary selection behind.
        for (String key : dictionary_keys(choices))
          if (valid_index(key, '-', layouts.length()))
            dicts.put(key, choices.getString(key, null));
        json.put(DICTIONARIES, dicts);
      }
    }
    if (categories.contains(TransferCategory.APP_RULES))
      prefs.put(LayoutGroups.KEY, new JSONArray(LayoutGroupsPreference.read(ui)));
    if (categories.contains(TransferCategory.APP_SELECTIONS))
    {
      SharedPreferences apps = LayoutGroupsPreference.selections(ctx);
      check(apps != null);
      json.put(SELECTIONS, new JSONArray(LayoutGroupsPreference.read(apps)));
    }
    if (categories.contains(TransferCategory.EXCLUSIONS))
    {
      SharedPreferences learning = LearningAppsPreference.prefs(ctx);
      check(learning != null);
      json.put(LearningAppsPreference.KEY, new JSONArray(
            learning.getStringSet(LearningAppsPreference.KEY, Collections.emptySet())));
    }
    return json;
  }

  private static Set<String> dictionary_keys(SharedPreferences prefs)
  {
    Set<String> keys = new HashSet<>();
    for (String key : prefs.getAll().keySet())
      if (key.startsWith(Dictionaries.SELECTION))
        keys.add(key);
    return keys;
  }

  private static boolean indexed(Set<TransferCategory> categories)
  {
    return categories.contains(TransferCategory.APP_RULES)
        || categories.contains(TransferCategory.APP_SELECTIONS)
        || categories.contains(TransferCategory.DICTIONARY_CHOICES);
  }

  private static JSONArray current_layouts(Context ctx) throws JSONException
  {
    SharedPreferences ui = PreferenceManager.getDefaultSharedPreferences(ctx);
    return new JSONArray(ui.getString(LayoutsPreference.KEY, "[\"system\"]"));
  }

  /** Match positions without sending layout names or custom XML. Normalize
      both encodings of the system layout and ignore JSON object key order. */
  private static String layout_id(JSONArray layouts) throws JSONException, IOException
  {
    JSONArray ordered = new JSONArray();
    for (int i = 0; i < layouts.length(); i++)
    {
      Object layout = layouts.get(i);
      if (layout instanceof String)
        ordered.put(layout);
      else
      {
        String xml = custom_xml(layouts.getJSONObject(i));
        ordered.put(xml == null ? "system" : new JSONArray().put(xml));
      }
    }
    byte[] bytes = ordered.toString().getBytes(StandardCharsets.UTF_8);
    return Base64.encodeToString(Utils.sha256().digest(bytes), Base64.NO_WRAP);
  }

  static TransferSettings parse(Context ctx, JSONObject json, Set<TransferCategory> categories)
      throws IOException, JSONException
  {
    try { return new TransferSettings(ctx, json, categories); }
    catch (RuntimeException e) { throw new IOException("Invalid keyboard settings", e); }
  }

  private TransferSettings(Context ctx, JSONObject json, Set<TransferCategory> categories)
      throws IOException, JSONException
  {
    Resources res = ctx.getResources();
    JSONObject prefs = json.getJSONObject(PREFERENCES);
    int fields = 1;
    if (categories.contains(TransferCategory.SETTINGS))
      read_settings(res, prefs);
    boolean include_layouts = categories.contains(TransferCategory.LAYOUTS);
    int count = 0;
    if (include_layouts || indexed(categories))
    {
      JSONArray layouts = include_layouts
          ? prefs.getJSONArray(LayoutsPreference.KEY) : current_layouts(ctx);
      count = layouts.length();
      check(count > 0 && count <= 256);
      if (include_layouts)
      {
        read_layouts(res, prefs, layouts);
        ordered_layouts = layout_id(layouts);
      }
      else
      {
        ordered_layouts = json.getString(LAYOUT_ID);
        fields++;
      }
      check_layouts(ctx, categories);
    }

    if (categories.contains(TransferCategory.APP_RULES))
      values.put(LayoutGroups.KEY, packages(prefs.getJSONArray(LayoutGroups.KEY), count, false));
    for (Iterator<String> it = prefs.keys(); it.hasNext();)
      check(values.containsKey(it.next()));
    selections = categories.contains(TransferCategory.APP_SELECTIONS)
        ? packages(json.getJSONArray(SELECTIONS), count, true) : null;
    if (selections != null)
      fields++;
    exclusions = categories.contains(TransferCategory.EXCLUSIONS)
        ? packages(json.getJSONArray(LearningAppsPreference.KEY), 0, false) : null;
    if (exclusions != null)
      fields++;
    dictionaries = categories.contains(TransferCategory.DICTIONARY_CHOICES)
        ? read_dictionaries(res, json.getJSONObject(DICTIONARIES), count) : null;
    if (dictionaries != null)
      fields++;
    check(json.length() == fields);
  }

  private static boolean keeps_assignments(Context ctx, Set<TransferCategory> categories)
      throws IOException
  {
    if (!categories.contains(TransferCategory.APP_RULES)
        && !LayoutGroupsPreference.read(PreferenceManager.getDefaultSharedPreferences(ctx)).isEmpty())
      return true;
    if (!categories.contains(TransferCategory.APP_SELECTIONS))
    {
      SharedPreferences apps = LayoutGroupsPreference.selections(ctx);
      check(apps != null);
      if (!LayoutGroupsPreference.read(apps).isEmpty())
        return true;
    }
    return !categories.contains(TransferCategory.DICTIONARY_CHOICES)
        && !dictionary_keys(Dictionaries.preferences(ctx)).isEmpty();
  }

  private void read_layouts(Resources res, JSONObject prefs, JSONArray layouts)
      throws IOException, JSONException
  {
    int count = layouts.length();
    for (int i = 0; i < count; i++)
      validate_layout(res, layouts.get(i));
    values.put(LayoutsPreference.KEY, layouts.toString());
    for (String key : POSITIONS)
    {
      Object index = prefs.get(key);
      check(index instanceof Integer && (int)index >= 0 && (int)index < count);
      values.put(key, index);
    }
  }

  /** Recheck after confirmation, including undo. A different order can silently
      move an assignment to an unrelated key layout. */
  void check_layouts(Context ctx, Set<TransferCategory> categories) throws IOException, JSONException
  {
    if (ordered_layouts != null &&
        (!categories.contains(TransferCategory.LAYOUTS) || keeps_assignments(ctx, categories)) &&
        !ordered_layouts.equals(layout_id(current_layouts(ctx))))
      throw new LayoutMismatch();
  }

  private void read_settings(Resources res, JSONObject prefs) throws IOException, JSONException
  {
    scalars(res, prefs, null, values);
    if (!prefs.has(APP_LAYOUTS_ENABLED))
      values.remove(APP_LAYOUTS_ENABLED);
    check(prefs.get(CLIPBOARD_ENABLED) instanceof Boolean);
    values.put(CLIPBOARD_ENABLED, prefs.get(CLIPBOARD_ENABLED));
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
  }

  private static Map<String, String> read_dictionaries(Resources res, JSONObject dicts, int count)
      throws IOException, JSONException
  {
    Map<String, String> dictionaries = new HashMap<>();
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
    return dictionaries;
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

  /** A system layout object has no custom XML. */
  private static String custom_xml(JSONObject item) throws IOException, JSONException
  {
    if ("system".equals(item.get("kind")))
    {
      check(item.length() == 1);
      return null;
    }
    check("custom".equals(item.get("kind")) && item.length() == 2 && item.get("xml") instanceof String);
    return item.getString("xml");
  }

  private static void validate_layout(Resources res, Object layout) throws IOException, JSONException
  {
    if (layout instanceof String)
    {
      check(layout.equals("system") || LayoutsPreference.layout_id_of_name(res, (String)layout) > 0);
      return;
    }
    check(layout instanceof JSONObject);
    String xml = custom_xml((JSONObject)layout);
    if (xml == null)
      return;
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

  private static Set<String> packages(JSONArray items, int count, boolean remembered)
      throws IOException, JSONException
  {
    Set<String> result = new HashSet<>();
    Set<String> seen = remembered ? new HashSet<>() : Collections.emptySet();
    for (int i = 0; i < items.length(); i++)
    {
      Object item = items.get(i);
      check(item instanceof String && result.add((String)item));
      String entry = (String)item;
      if (count > 0)
      {
        check(valid_index(entry, ':', count));
        String key = entry.substring(0, entry.lastIndexOf(':'));
        check(LayoutGroups.valid_assignment_key(key, remembered) && (!remembered || seen.add(key)));
      }
      else
        check(Utils.valid_package_name(entry));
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
    SharedPreferences apps = selections == null ? null : LayoutGroupsPreference.selections(ctx);
    SharedPreferences learning = exclusions == null ? null : LearningAppsPreference.prefs(ctx);
    if ((selections != null && apps == null) || (exclusions != null && learning == null))
      throw new IllegalStateException("Unlock required");
    if (selections != null)
      LayoutGroupsPreference.write(apps, selections);
    if (exclusions != null)
      learning.edit().putStringSet(LearningAppsPreference.KEY, exclusions).apply();
    if (dictionaries != null)
    {
      SharedPreferences dicts = Dictionaries.preferences(ctx);
      SharedPreferences.Editor edit = dicts.edit();
      for (String key : dictionary_keys(dicts))
        edit.remove(key);
      DirectBootAwarePreferences.put_entries(edit, dictionaries);
      edit.apply();
    }

    refresh_keyboard(ctx, values);
  }

  /** Notify Keyboard2 only after all of the private stores are ready. */
  static void refresh_keyboard(Context ctx, Map<String, Object> values)
  {
    SharedPreferences keyboard = PreferenceManager.getDefaultSharedPreferences(ctx);
    if (Build.VERSION.SDK_INT >= 24)
    {
      // The IME owns positions and the clipboard toggle. Remove their stale
      // UI copies only when the corresponding section was selected.
      if (!values.isEmpty())
      {
        SharedPreferences.Editor ui = keyboard.edit();
        DirectBootAwarePreferences.put_entries(ui, values);
        if (values.containsKey(PORTRAIT))
          ui.remove(PORTRAIT).remove(LANDSCAPE);
        if (values.containsKey(CLIPBOARD_ENABLED))
          ui.remove(CLIPBOARD_ENABLED);
        ui.apply();
      }
      keyboard = DirectBootAwarePreferences.get_protected_prefs(ctx);
    }
    SharedPreferences.Editor edit = keyboard.edit();
    DirectBootAwarePreferences.put_entries(edit, values);
    edit.putInt("settings_revision", keyboard.getInt("settings_revision", 0) + 1).apply();
  }
}
