package juloo.keyboard2;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import androidx.core.math.MathUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import juloo.cdict.Cdict;
import juloo.keyboard2.dict.Dictionaries;
import juloo.keyboard2.prefs.CustomExtraKeysPreference;
import juloo.keyboard2.prefs.ExtraKeysPreference;
import juloo.keyboard2.prefs.LayoutGroupsPreference;
import juloo.keyboard2.prefs.LayoutsPreference;
import juloo.keyboard2.suggestions.GermanModel;

public final class Config extends ConfigPrefs
{
  /**
   * Width of the Android phones is around 300-600dp in portrait, 600-1400dp in landscape,
   * depending on the user's size settings.
   *
   * 600 dp seems a reasonable midpoint to determine whether the current orientation of the device is "wide"
   * (landsacpe, tablet, unfolded foldable etc.) or not, to switch to a different layout.
   */
  public static final int WIDE_DEVICE_THRESHOLD = 600;

  private final SharedPreferences _prefs;

  // From resources
  public final float marginTop;
  public final float keyPadding;

  public final float labelTextSize;
  public final float sublabelTextSize;

  // From preferences
  /** [null] represent the [system] layout. */
  public List<KeyboardData> layouts;
  private final LayoutGroups _groups = new LayoutGroups();
  private SharedPreferences _layout_selections;
  public boolean show_numpad = false;
  public float swipe_dist_px;
  public float slide_step_px;
  public float margin_bottom;
  public int keyboard_rows_height_pixels;
  public int screenHeightPixels;
  public float horizontal_margin;
  public float key_vertical_margin_ratio;
  public float key_horizontal_margin_ratio;
  public int labelBrightness; // 0 - 255
  public int keyboardOpacity; // 0 - 255
  public float customBorderRadius; // 0 - 1
  public float customBorderLineWidth; // dp
  public int keyOpacity; // 0 - 255
  public int keyActivatedOpacity; // 0 - 255
  public float characterSize; // Ratio
  public float suggestions_text_scale;
  public int theme; // Values are R.style.*
  public boolean clipboard_history_enabled;

  // Dynamically set
  /** Configuration options implied by the connected editor. */
  public EditorConfig editor_config;
  public boolean shouldOfferVoiceTyping;
  public ExtraKeys extra_keys_subtype;
  public Map<KeyValue, KeyboardData.PreferredPos> extra_keys_param;
  public Map<KeyValue, KeyboardData.PreferredPos> extra_keys_custom;
  public DeviceLocales device_locales = null;
  public Cdict current_dictionary = null; // Might be 'null'.
  public Cdict emoji_dictionary = null; // Might be 'null'.
  public GermanModel german_model;
  public String current_dictionary_name = null; // Internal name for the current dictionary
  /** Whether to show the dictionary switching button in the candidates view. */
  public boolean should_show_dictionary_switch = false;
  public IKeyEventHandler handler;
  public boolean orientation_landscape = false;
  public boolean foldable_unfolded = false;
  public boolean wide_screen = false;
  /** Index in 'layouts' of the currently used layout. See
      [current_layout_index()]. */
  int _current_layout_id_narrow;
  int _current_layout_id_wide;
  /** Override [_current_layout] when not null. */
  KeyboardData _current_special_layout = null;
  KeyboardData _current_layout;
  /** Whether to automatically split the layout. */
  public boolean split_layout;

  private Config(SharedPreferences prefs, Resources res,
      Boolean foldableUnfolded, Dictionaries dicts)
  {
    _prefs = prefs;
    editor_config = new EditorConfig();
    // static values
    marginTop = res.getDimension(R.dimen.margin_top);
    keyPadding = res.getDimension(R.dimen.key_padding);
    labelTextSize = 0.33f;
    sublabelTextSize = 0.22f;
    // from prefs
    refresh(res, foldableUnfolded, dicts);
    // initialized later
    shouldOfferVoiceTyping = false;
    extra_keys_subtype = null;
  }

  /*
   ** Reload prefs
   */
  public void refresh(Resources res, Boolean foldableUnfolded, Dictionaries dicts)
  {
    load(_prefs);
    if (!german_context || !suggestions)
      german_model = null;
    else if (german_model == null)
      german_model = GermanModel.load(res);
    DisplayMetrics dm = res.getDisplayMetrics();
    orientation_landscape = res.getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    foldable_unfolded = foldableUnfolded;

    switch (super.show_numpad)
    {
      case Always: show_numpad = true; break;
      case Landscape: show_numpad = orientation_landscape; break;
      case Never: show_numpad = false; break;
    }
    int keyboardHeightPercent = (int)oriented(
        keyboard_height, keyboard_height_landscape,
        keyboard_height_unfolded, keyboard_height_landscape_unfolded);
    layouts = LayoutsPreference.load_from_preferences(res, _prefs);
    // The baseline for the swipe distance correspond to approximately the
    // width of a key in portrait mode, as most layouts have 10 columns.
    // Multipled by the DPI ratio because most swipes are made in the diagonals.
    // The option value uses an unnamed scale where the baseline is around 25.
    float dpi_ratio = Math.max(dm.xdpi, dm.ydpi) / Math.min(dm.xdpi, dm.ydpi);
    float swipe_scaling = Math.min(dm.widthPixels, dm.heightPixels) / 10.f * dpi_ratio;
    swipe_dist_px = swipe_dist / 25.f * swipe_scaling;
    slide_step_px = slider_sensitivity / 100.f * swipe_scaling;
    margin_bottom = dip_to_px(dm, oriented(
          margin_bottom_portrait, margin_bottom_landscape,
          margin_bottom_portrait_unfolded, margin_bottom_landscape_unfolded));
    key_vertical_margin_ratio = dip_to_px(dm, key_vertical_margin) / 100;
    key_horizontal_margin_ratio = dip_to_px(dm, key_horizontal_margin) / 100;
    // Label brightness is used as the alpha channel
    labelBrightness = label_brightness * 255 / 100;
    // Keyboard opacity
    keyboardOpacity = keyboard_opacity * 255 / 100;
    keyOpacity = key_opacity * 255 / 100;
    keyActivatedOpacity = key_activated_opacity * 255 / 100;
    // keyboard border settings
    customBorderRadius = custom_border_radius / 100.f;
    customBorderLineWidth = dip_to_px(dm, custom_border_line_width);
    screenHeightPixels = dm.heightPixels;
    // Row height is proportional to the screen size.
    // The keyboard is keyboardHeightPercent of the screen height on 16/9
    // screens (or less) and with a 3.95 high layout (in KeyboardData unit)
    float base_height = Math.min(dm.heightPixels, dm.widthPixels * 16.f / 9.f);
    keyboard_rows_height_pixels = (int)(base_height * keyboardHeightPercent / 395);
    horizontal_margin = dip_to_px(dm, oriented(
          horizontal_margin_portrait, horizontal_margin_landscape,
          horizontal_margin_portrait_unfolded, horizontal_margin_landscape_unfolded));
    float characterSizeScale = orientation_landscape ? 1.25f : 1.f;
    characterSize = character_size * characterSizeScale;
    suggestions_count_left = MathUtils.clamp(suggestions_count_left, 0, 3);
    suggestions_count_right = MathUtils.clamp(suggestions_count_right, 0, 3);
    suggestions_key_width = MathUtils.clamp(suggestions_key_width, 1.5f, 4f);
    suggestions_offset_left = MathUtils.clamp(suggestions_offset_left, 0f, 3f);
    suggestions_offset_right = MathUtils.clamp(suggestions_offset_right, 0f, 3f);
    suggestions_text_scale = MathUtils.clamp(suggestions_text_percent, 40, 120) / 100f;
    theme = getThemeId(res, super.theme);
    extra_keys_param = ExtraKeysPreference.get_extra_keys(_prefs);
    extra_keys_custom = CustomExtraKeysPreference.get(_prefs);
    // Set by the keyboard itself, these have no UI and no entry in [ConfigPrefs].
    clipboard_history_enabled = _prefs.getBoolean("clipboard_history_enabled", false);
    _current_layout_id_narrow = _prefs.getInt("current_layout_portrait", 0);
    _current_layout_id_wide = _prefs.getInt("current_layout_landscape", 0);
    float screen_width_dp = dm.widthPixels / dm.density;
    wide_screen = screen_width_dp >= WIDE_DEVICE_THRESHOLD;
    switch (super.split_layout)
    {
      case Wide: split_layout = wide_screen; break;
      case Landscape: split_layout = orientation_landscape; break;
      case Never: split_layout = false; break;
    }
  }

  /** Number of visible word slots, excluding emoji. */
  public int suggestion_count()
  {
    return suggestions_count_left + suggestions_count_right;
  }

  /** Current layout. */

  void refresh_layout_group(Context context)
  {
    _layout_selections = app_layouts_enabled
        ? LayoutGroupsPreference.selections(context) : null;
    _groups.refresh(LayoutGroupsPreference.read(app_layouts_enabled ? _prefs : null),
        app_layouts_enabled ? editor_config.packageName : null, layouts.size(),
        wide_screen, LayoutGroupsPreference.read(_layout_selections));
  }

  public void refresh_device_locale(Resources res, DeviceLocales locs)
  {
    shouldOfferVoiceTyping = true;
    device_locales = locs;
    KeyboardData default_layout = null;
    if (locs.default_ != null)
    {
      String layout_name = locs.default_.default_layout;
      if (layout_name != null)
        default_layout = LayoutsPreference.layout_of_string(res, layout_name);
    }
    extra_keys_subtype = locs.extra_keys();
    if (default_layout == null)
      default_layout = KeyboardData.load(res, R.xml.latn_qwerty_us);
    _current_layout = default_layout;
  }

  /** Not taking special layout into account. */
  KeyboardData current_layout_unmodified()
  {
    KeyboardData layout = null;
    int layout_i = current_layout_index();
    if (layout_i >= layouts.size())
      layout_i = 0;
    if (layout_i < layouts.size())
      layout = layouts.get(layout_i);
    if (layout == null)
      layout = _current_layout;
    return layout;
  }

  /** Layout currently visible. */
  public KeyboardData current_layout()
  {
    if (_current_special_layout != null)
      return _current_special_layout;
    return LayoutModifier.modify_layout(current_layout_unmodified());
  }

  public int current_layout_index()
  {
    return _groups.current(wide_screen
        ? _current_layout_id_wide : _current_layout_id_narrow);
  }

  public void set_current_layout(int l)
  {
    _current_special_layout = null;
    if (_groups.select_for_app(l))
    {
      LayoutGroupsPreference.write(_layout_selections, _groups.selections());
      return;
    }
    if (wide_screen)
      _current_layout_id_wide = l;
    else
      _current_layout_id_narrow = l;
    SharedPreferences.Editor e = _prefs.edit();
    e.putInt("current_layout_portrait", _current_layout_id_narrow);
    e.putInt("current_layout_landscape", _current_layout_id_wide);
    e.apply();
  }

  public void incr_current_layout(int delta)
  {
    int s = layouts.size();
    if (s > 0)
      set_current_layout(_groups.next(current_layout_index(), delta, s));
  }

  public void set_special_layout(KeyboardData l)
  {
    _current_special_layout = l;
  }

  /** Select the special layout implied by the connected editor, if any.
      [editor_config] must be up to date. */
  public void refresh_special_layout(Resources res)
  {
    _current_special_layout = null;
    if (!editor_config.numeric_layout)
      return;
    switch (number_entry_layout)
    {
      case Pin:
        _current_special_layout = load_pinentry(res, orientation_landscape ?
            R.xml.pin_landscape : R.xml.pin);
        break;
      case Number:
        _current_special_layout = load_numeric_layout(res);
        break;
    }
  }

  /** Load a layout that contains a numpad. */
  public KeyboardData load_numpad(Resources res, int layout_id)
  {
    return LayoutModifier.modify_numpad(KeyboardData.load(res, layout_id),
        current_layout_unmodified());
  }

  public KeyboardData load_numeric_layout(Resources res)
  {
    return load_numpad(res, orientation_landscape ?
        R.xml.numeric_landscape : R.xml.numeric);
  }

  private KeyboardData load_pinentry(Resources res, int layout_id)
  {
    return LayoutModifier.modify_pinentry(KeyboardData.load(res, layout_id),
        current_layout_unmodified());
  }

  /** - */

  public void set_clipboard_history_enabled(boolean e)
  {
    clipboard_history_enabled = e;
    _prefs.edit().putBoolean("clipboard_history_enabled", e).apply();
  }

  private static float dip_to_px(DisplayMetrics dm, float value)
  {
    return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, dm);
  }

  /** Select the value matching the orientation and the fold state. */
  private float oriented(float port, float land, float port_unfolded,
      float land_unfolded)
  {
    if (foldable_unfolded)
      return orientation_landscape ? land_unfolded : port_unfolded;
    return orientation_landscape ? land : port;
  }

  private static int getThemeId(Resources res, String theme_name)
  {
    int night_mode = res.getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
    switch (theme_name)
    {
      case "light": return R.style.Light;
      case "black": return R.style.Black;
      case "altblack": return R.style.AltBlack;
      case "dark": return R.style.Dark;
      case "white": return R.style.White;
      case "epaper": return R.style.ePaper;
      case "desert": return R.style.Desert;
      case "jungle": return R.style.Jungle;
      case "monetlight": return R.style.MonetLight;
      case "monetdark": return R.style.MonetDark;
      case "monet":
        if ((night_mode & Configuration.UI_MODE_NIGHT_NO) != 0)
          return R.style.MonetLight;
        return R.style.MonetDark;
      case "rosepine": return R.style.RosePine;
      case "everforestlight": return R.style.EverforestLight;
      case "cobalt": return R.style.Cobalt;
      case "pine": return R.style.Pine;
      case "epaperblack": return R.style.ePaperBlack;
      case "dracula": return R.style.Dracula;
      case "gradientpurplepink": return R.style.GradientPurplePink;
      default:
      case "system":
        if ((night_mode & Configuration.UI_MODE_NIGHT_NO) != 0)
          return R.style.Light;
        return R.style.Dark;
    }
  }

  private static Config _globalConfig = null;

  public static void initGlobalConfig(SharedPreferences prefs, Resources res,
      Boolean foldableUnfolded, Dictionaries dicts)
  {
    migrate(prefs);
    _globalConfig = new Config(prefs, res, foldableUnfolded, dicts);
    LayoutModifier.init(_globalConfig, res);
  }

  public static Config globalConfig()
  {
    return _globalConfig;
  }

  public static SharedPreferences globalPrefs()
  {
    return _globalConfig._prefs;
  }

  public static interface IKeyEventHandler
  {
    public void key_down(KeyValue value, boolean is_swipe);
    public void key_up(KeyValue value, Pointers.Modifiers mods);
    public void mods_changed(Pointers.Modifiers mods);
    public void suggestion_entered(String text);
    public default void dictionary_changed() {}
  }

  /** Config migrations. */

  private static int CONFIG_VERSION = 6;

  public static void migrate(SharedPreferences prefs)
  {
    int saved_version = prefs.getInt("version", CONFIG_VERSION);
    if (saved_version == CONFIG_VERSION)
      return;
    Logs.debug_config_migration(saved_version, CONFIG_VERSION);
    SharedPreferences.Editor e = prefs.edit();
    e.putInt("version", CONFIG_VERSION);
    switch (saved_version)
    {
      case 0:
        // Primary, secondary and custom layout options are merged into the new
        // Layouts option.
        List<LayoutsPreference.Layout> l = new ArrayList<LayoutsPreference.Layout>();
        l.add(migrate_layout(prefs.getString("layout", "system")));
        String snd_layout = prefs.getString("second_layout", "none");
        if (snd_layout != null && !snd_layout.equals("none"))
          l.add(migrate_layout(snd_layout));
        String custom_layout = prefs.getString("custom_layout", "");
        if (custom_layout != null && !custom_layout.equals(""))
          l.add(LayoutsPreference.CustomLayout.parse(custom_layout));
        LayoutsPreference.save_to_preferences(e, l);
        // Fallthrough
      case 1:
        boolean add_number_row = prefs.getBoolean("number_row", false);
        e.putString("number_row", add_number_row ? "no_symbols" : "no_number_row");
        // Fallthrough
      case 2:
        if (!prefs.contains("number_entry_layout")) {
          e.putString("number_entry_layout", prefs.getBoolean("pin_entry_enabled", true) ? "pin" : "number");
        }
        // Fallthrough
      case 3:
        e.putString("change_method_key_replacement",
            prefs.getBoolean("switch_input_immediate", false) ? "prev" : "picker");
        // Fallthrough
      case 4:
        migrate_extra_keys(prefs, e);
        // Fallthrough
      case 5:
        migrate_to_int(prefs, e, "margin_bottom_portrait");
        migrate_to_int(prefs, e, "margin_bottom_landscape");
        migrate_to_int(prefs, e, "margin_bottom_portrait_unfolded");
        migrate_to_int(prefs, e, "margin_bottom_landscape_unfolded");
        migrate_to_int(prefs, e, "horizontal_margin_portrait");
        migrate_to_int(prefs, e, "horizontal_margin_landscape");
        migrate_to_int(prefs, e, "horizontal_margin_portrait_unfolded");
        migrate_to_int(prefs, e, "horizontal_margin_landscape_unfolded");
        migrate_to_float(prefs, e, "key_vertical_margin");
        migrate_to_float(prefs, e, "key_horizontal_margin");
        migrate_to_float(prefs, e, "custom_border_line_width");
        if ("1".equals(prefs.getString("show_numpad", null)))
          e.putString("show_numpad", "never");
        // Fallthrough
      case 6:
      default: break;
    }
    e.apply();
  }

  /** Migrate preference previously stored as float to int. */
  private static void migrate_to_int(SharedPreferences prefs,
      SharedPreferences.Editor e, String key)
  {
    if (!prefs.contains(key))
      return;
    try { prefs.getInt(key, 0); }
    catch (Exception _e) { e.putInt(key, (int)prefs.getFloat(key, 0.f)); }
  }

  private static void migrate_to_float(SharedPreferences prefs,
      SharedPreferences.Editor e, String key)
  {
    if (!prefs.contains(key))
      return;
    try { prefs.getFloat(key, 0.f); }
    catch (Exception _e) { e.putFloat(key, (float)prefs.getInt(key, 0)); }
  }

  /** The [extra_key_<name>] options are merged into the new ExtraKeys option.
      Only the keys that the user changed are kept, the other keys keep using
      their default value. */
  private static void migrate_extra_keys(SharedPreferences prefs,
      SharedPreferences.Editor e)
  {
    Map<String, Boolean> sel = new TreeMap<String, Boolean>();
    for (String key_name : ExtraKeysPreference.extra_keys)
    {
      String key = "extra_key_" + key_name;
      if (prefs.contains(key))
        sel.put(key_name, prefs.getBoolean(key, false));
      e.remove(key);
    }
    ExtraKeysPreference.save_to_preferences(e, sel);
  }

  private static LayoutsPreference.Layout migrate_layout(String name)
  {
    if (name == null || name.equals("system"))
      return new LayoutsPreference.SystemLayout();
    return new LayoutsPreference.NamedLayout(name);
  }
}
