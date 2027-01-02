#!/usr/bin/env python

# Generate the settings activity and ConfigPrefs.java from a single definition.
#
# To update the generated files, run 'gradle test'.

import xml.etree.ElementTree as ET
from itertools import chain

def preferences():
  return [
    Category("pref_category_layout", [
      Custom("juloo.keyboard2.prefs.LayoutsPreference"),
      Screen("pref_app_layouts", [
        Bool("app_layouts_enabled", False, title="pref_app_layouts_enable"),
        Custom("juloo.keyboard2.prefs.LayoutGroupsPreference",
          title="pref_layout_groups", summary="@string/pref_layout_groups_summary",
          dependency="app_layouts_enabled"),
      ]),
      Screen("pref_extra_keys_title", [
        Category("pref_extra_keys_custom", [
          Custom("juloo.keyboard2.prefs.CustomExtraKeysPreference"),
        ]),
        Category("pref_extra_keys_internal", [
          Custom("juloo.keyboard2.prefs.ExtraKeysPreference"),
        ]),
      ]),
      Enum("number_row", [
        ("no_number_row", "pref_show_number_row_no_number_row"),
        ("no_symbols", "pref_show_number_row_no_symbols"),
        ("symbols", "pref_show_number_row_symbols"),
      ], title="pref_number_row_title"),
      Enum("show_numpad", [
        ("never", "pref_show_numpad_never"),
        ("landscape", "pref_show_numpad_landscape"),
        ("always", "pref_show_numpad_always"),
      ], title="pref_show_numpad_title"),
      Enum("numpad_layout", [
        ("high_first", "pref_numpad_layout_e_high_first"),
        ("low_first", "pref_numpad_layout_e_low_first"),
      ], title="pref_numpad_layout"),
      Enum("split_layout", [
        ("wide", "pref_split_layout_wide"),
        ("landscape", "pref_split_layout_landscape"),
        ("never", "pref_split_layout_never"),
      ], title="pref_split_layout"),
    ]),

    Category("pref_category_suggestions", [
      Bool("suggestions", True, title="pref_suggestions_title",
           summary="@string/pref_suggestions_summary"),
      Screen("pref_suggestion_keys", [
        Int("suggestions_count_left", 2, 0, 3,
            title="pref_suggestions_count_left", summary="%s"),
        Int("suggestions_count_right", 2, 0, 3,
            title="pref_suggestions_count_right", summary="%s"),
        Float("suggestions_key_width", 3.0, 1.5, 4,
              title="pref_suggestions_key_width", summary="@string/pref_key_widths"),
        Int("suggestions_text_percent", 80, 40, 120,
            title="pref_suggestions_text_size", summary="%s%%"),
        Float("suggestions_offset_left", 0.0, 0, 3,
              title="pref_suggestions_offset_left", summary="@string/pref_key_widths"),
        Float("suggestions_offset_right", 0.0, 0, 3,
              title="pref_suggestions_offset_right", summary="@string/pref_key_widths"),
      ]),
      Bool("space_bar_auto_complete", False,
           title="pref_space_bar_auto_complete_title",
           summary="@string/pref_space_bar_auto_complete_summary"),
      Bool("suggestions_add_space", True,
           title="pref_suggestions_add_space_title",
           summary="@string/pref_suggestions_add_space_summary"),
      Bool("german_context", True,
           title="pref_german_context_title",
           summary="@string/pref_german_context_summary"),
      Bool("learn_locally", False, dependency="german_context",
           title="pref_learn_locally", summary="@string/pref_learn_locally_summary"),
      Custom("juloo.keyboard2.prefs.LearningAppsPreference", attrs={"android:key": "learning_exclusions"},
             title="pref_learning_exclusions", summary="@string/pref_learning_exclusions_summary"),
      Custom("Preference", attrs={"android:key": "add_vocabulary"}, dependency="learn_locally",
             title="pref_add_vocabulary", summary="@string/pref_add_vocabulary_summary"),
      Custom("Preference", attrs={"android:key": "clear_vocabulary"},
             title="pref_clear_vocabulary", summary="@string/pref_clear_vocabulary_summary"),
      Custom("Preference", attrs={"android:key": "device_transfer"},
             title="transfer_title", summary="@string/transfer_summary"),
    ]),

    Category("pref_category_typing", [
      One_of("swipe_dist", [
        ("5", "pref_swipe_dist_e_very_short"),
        ("7.5", "pref_swipe_dist_e_short"),
        ("15", "pref_swipe_dist_e_default"),
        ("25", "pref_swipe_dist_e_far"),
        ("35", "pref_swipe_dist_e_very_far"),
      ], default="15", type_=TYPE.float_of_string,
         title="pref_swipe_dist_title",
         summary="@string/pref_swipe_dist_summary"),
      One_of("circle_sensitivity", [
        ("2", "pref_circle_sensitivity_e_high"),
        ("3", "pref_circle_sensitivity_e_medium"),
        ("4", "pref_circle_sensitivity_e_low"),
        ("12", "pref_circle_sensitivity_e_disabled"),
      ], type_=TYPE.int_of_string, title="pref_circle_sensitivity_title"),
      One_of("slider_sensitivity", [
        ("60", "pref_slider_sensitivity_slow"),
        ("30", "pref_slider_sensitivity_medium"),
        ("15", "pref_slider_sensitivity_fast"),
      ], default="30", type_=TYPE.float_of_string,
         title="pref_slider_sensitivity_title"),
      Int("longpress_timeout", 600, 50, 2000,
          title="pref_long_timeout_title", summary="%sms"),
      Bool("keyrepeat_enabled", True, title="pref_keyrepeat_enabled"),
      Int("longpress_interval", 65, 5, 100,
          title="pref_long_interval_title", summary="%sms",
          dependency="keyrepeat_enabled"),
      Bool("lock_double_tap", False, title="pref_lock_double_tap_title",
           summary="@string/pref_lock_double_tap_summary"),
      Enum("physical_keyboard_behavior", [
        ("hide", "pref_physical_keyboard_behavior_hide"),
        ("show", "pref_physical_keyboard_behavior_show"),
      ], title="pref_physical_keyboard_behavior"),
    ]),

    Category("pref_category_behavior", [
      Bool("autocapitalisation", True, title="pref_autocapitalisation_title",
           summary="@string/pref_autocapitalisation_summary"),
      Enum("change_method_key_replacement", [
        ("picker", "pref_change_method_key_replacement_e_picker"),
        ("prev", "pref_change_method_key_replacement_e_prev"),
        ("next", "pref_change_method_key_replacement_e_next"),
      ], default="prev", title="pref_change_method_key_replacement_title"),
      Bool("vibrate_custom", False, title="pref_vibrate_custom"),
      Int("vibrate_duration", 20, 0, 100,
          title="pref_vibrate_duration_title", summary="%sms",
          dependency="vibrate_custom"),
      Enum("number_entry_layout", [
        ("pin", "pref_number_entry_layout_pin"),
        ("number", "pref_number_entry_layout_number"),
        ("normal", "pref_number_entry_layout_normal"),
      ], title="pref_number_entry_title"),
    ]),

    Category("pref_category_style", [
      One_of("theme", [
        ("system", "pref_theme_e_system"),
        ("dark", "pref_theme_e_dark"),
        ("light", "pref_theme_e_light"),
        ("black", "pref_theme_e_black"),
        ("altblack", "pref_theme_e_altblack"),
        ("white", "pref_theme_e_white"),
        ("epaper", "pref_theme_e_epaper"),
        ("desert", "pref_theme_e_desert"),
        ("jungle", "pref_theme_e_jungle"),
        ("monet", "pref_theme_e_monet"),
        ("monetlight", "pref_theme_e_monetlight"),
        ("monetdark", "pref_theme_e_monetdark"),
        ("rosepine", "pref_theme_e_rosepine"),
        ("everforestlight", "pref_theme_e_everforestlight"),
        ("cobalt", "pref_theme_e_cobalt"),
        ("pine", "pref_theme_e_pine"),
        ("epaperblack", "pref_theme_e_epaperblack"),
        ("dracula", "pref_theme_e_dracula"),
        ("gradientpurplepink", "pref_theme_e_gradientpurplepink"),
      ], title="pref_theme"),
      Int("label_brightness", 100, 50, 100,
          title="pref_label_brightness", summary="%s%%"),
      Int("keyboard_opacity", 100, 0, 100,
          title="pref_keyboard_opacity", summary="%s%%"),
      Int("key_opacity", 100, 0, 100,
          title="pref_key_opacity", summary="%s%%"),
      Int("key_activated_opacity", 100, 0, 100,
          title="pref_key_activated_opacity", summary="%s%%"),
      Screen("pref_margin_bottom_title", [
        Int("margin_bottom_portrait", 7, 0, 250,
            title="pref_portrait", summary="%sdp"),
        Int("margin_bottom_landscape", 3, 0, 120,
            title="pref_landscape", summary="%sdp"),
        Int("margin_bottom_portrait_unfolded", 7, 0, 250,
            title="pref_portrait_unfolded", summary="%sdp"),
        Int("margin_bottom_landscape_unfolded", 3, 0, 250,
            title="pref_landscape_unfolded", summary="%sdp"),
      ]),
      Screen("pref_keyboard_height_title", [
        Int("keyboard_height", 35, 10, 100,
            title="pref_portrait", summary="%s%%"),
        Int("keyboard_height_landscape", 50, 20, 65,
            title="pref_landscape", summary="%s%%"),
        Int("keyboard_height_unfolded", 35, 10, 50,
            title="pref_portrait_unfolded", summary="%s%%"),
        Int("keyboard_height_landscape_unfolded", 50, 20, 65,
            title="pref_landscape_unfolded", summary="%s%%"),
      ]),
      Screen("pref_horizontal_margin_title", [
        Int("horizontal_margin_portrait", 3, 0, 30,
            title="pref_portrait", summary="%sdp"),
        Int("horizontal_margin_landscape", 28, 0, 200,
            title="pref_landscape", summary="%sdp"),
        Int("horizontal_margin_portrait_unfolded", 3, 0, 30,
            title="pref_portrait_unfolded", summary="%sdp"),
        Int("horizontal_margin_landscape_unfolded", 28, 0, 200,
            title="pref_landscape_unfolded", summary="%sdp"),
      ]),
      Float("character_size", 1.15, 0.75, 1.5,
            title="pref_character_size_title",
            summary="@string/pref_character_size_summary"),
      Float("key_vertical_margin", 1.5, 0, 5,
            title="pref_key_vertical_space", summary="%s%%"),
      Float("key_horizontal_margin", 2, 0, 5,
            title="pref_key_horizontal_space", summary="%s%%"),
      Bool("border_config", False, title="pref_border_config_title"),
      Int("custom_border_radius", 0, 0, 100,
          title="pref_corners_radius_title", summary="%s%%",
          dependency="border_config"),
      Float("custom_border_line_width", 0, 0, 5,
            title="pref_border_width_title", summary="%sdp",
            dependency="border_config"),
    ]),

    Category("pref_category_clipboard", [
      One_of("clipboard_history_duration", [
        ("1", "pref_clipboard_history_duration_1"),
        ("5", "pref_clipboard_history_duration_5"),
        ("30", "pref_clipboard_history_duration_30"),
        ("-1", "pref_clipboard_history_duration_stop"),
      ], default="5", type_=TYPE.int_of_string,
         title="pref_clipboard_history_duration"),
    ]),
  ]

def bool_value(v): return "true" if v else "false"
def int_value(v): return str(int(v))
def float_value(v): return "%rf" % float(v)
def string_value(v): return '"%s"' % v

class Type:
    def __init__(self, typ, getter, java_value, xml_value, conv_code=None):
        self.typ = typ
        self.getter = getter
        self.java_value = java_value
        self.xml_value = xml_value
        self.conv_code = conv_code

    def java_load(self, key, default):
        return 'prefs.%s("%s", %s)' % (
                self.getter, key, self.java_value(default))

class ConvType(Type):
    def __init__(self, type_, stored, conv, conv_code):
        super().__init__(
                type_.typ, stored.getter, type_.java_value, stored.xml_value,
                conv_code=conv_code)
        self.stored = stored
        self.conv = conv

    def java_load(self, key, default):
        return "%s(%s, %s)" % (
                self.conv, self.stored.java_load(key, default),
                self.java_value(default))

def enum_type(name, values):
    name = name.capitalize()
    def value(c): return "%s.%s" % (name, c.capitalize())
    type_ = Type(name, "", value, str)
    constrs = [ ( k, k.capitalize() ) for k, _ in values ]
    return ConvType(type_, TYPE.string, "%s.of_string" % name, """
  static enum %(name)s
  {
    %(constrs)s;

    static %(name)s of_string(String s, %(name)s def)
    {
      switch (s)
      {
        %(cases)s
        default: return def;
      }
    }
  }""" % {
      "name": name,
      "constrs": ",\n    ".join(( c for _, c in constrs )),
      "cases": "\n        ".join((
          "case \"%s\": return %s;" % (s, c) for s, c in constrs
          ))
      })

class TYPE:
    boolean = Type("boolean", "getBoolean", bool_value, bool_value)
    int = Type("int", "getInt", int_value, str)
    float = Type("float", "getFloat", float_value, str)
    string = Type("String", "getString", string_value, str)

    int_of_string = ConvType(int, string, "int_of_string", """
  static int int_of_string(String s, int def)
  {
    try { return Integer.parseInt(s); }
    catch (Exception _e) { return def; }
  }""")

    float_of_string = ConvType(float, string, "float_of_string", """
  static float float_of_string(String s, float def)
  {
    try { return Float.parseFloat(s); }
    catch (Exception _e) { return def; }
  }""")

class BasePref:
    def __init__(self, pref_class, attrs={}, title=None, summary=None,
                 dependency=None):
        attrs = dict(attrs)
        if title is not None:
            attrs["android:title"] = "@string/" + title
        if summary is not None:
            attrs["android:summary"] = summary
        if dependency is not None:
            attrs["android:dependency"] = dependency
        self.pref_class = pref_class
        self.attrs = attrs

    def settings_element(self, parent):
        return ET.SubElement(parent, self.pref_class, attrib=self.attrs)

    def arrays_elements(self, parent): pass

    def java_bindings(self): return []

class ValuePref(BasePref):
    """Preference that has a value in ConfigPrefs.java."""

    def __init__(self, pref_class, key, default, type_, attrs={}, **kw):
        attrs = {
                "android:key": key,
                "android:defaultValue": type_.xml_value(default),
                **attrs
                }
        super().__init__(pref_class, attrs=attrs, **kw)
        self.java_binding = { "key": key, "type": type_, "default": default }

    def java_bindings(self):
        yield self.java_binding

class Bool(ValuePref):
    def __init__(self, key, default, **kw):
        super().__init__("CheckBoxPreference", key, default, TYPE.boolean,
                         **kw)

class Int(ValuePref):
    def __init__(self, key, default, min, max, **kw):
        attrs = { "min": str(min), "max": str(max) }
        super().__init__(
                "juloo.keyboard2.prefs.IntSlideBarPreference", key, default,
                TYPE.int, attrs=attrs, **kw)

class Float(ValuePref):
    def __init__(self, key, default, min, max, **kw):
        attrs = { "min": str(min), "max": str(max) }
        super().__init__(
                "juloo.keyboard2.prefs.SlideBarPreference", key, default,
                TYPE.float, attrs=attrs, **kw)

class One_of(ValuePref):
    """Generate a value in ConfigPrefs.java and arrays in prefs_values.xml."""

    def __init__(self, key, values, default=None, type_=TYPE.string,
                 summary="%s", **kw):
        if default is None:
            default = values[0][0]
        arr_entries = "pref_%s_entries" % key
        arr_values = "pref_%s_values" % key
        self.arrays = [
                ( arr_entries, [ "@string/" + s for _, s in values ] ),
                ( arr_values, [ v for v, _ in values ] )
                ]
        attrs = {
                "android:entries": "@array/" + arr_entries,
                "android:entryValues": "@array/" + arr_values
                }
        super().__init__(
                "ListPreference", key, default, type_, summary=summary,
                attrs=attrs, **kw)

    def arrays_elements(self, parent):
        for name, items in self.arrays:
            arr = ET.SubElement(parent, "string-array", attrib={ "name": name })
            for it in items:
                ET.SubElement(arr, "item").text = it

class Enum(One_of):
    """Like One_of but also generate a Java enum."""

    def __init__(self, key, values, **kw):
        super().__init__(key, values, type_=enum_type(key, values), **kw)

class Custom(BasePref): pass

class Group(BasePref):
    def __init__(self, pref_class, title, children):
        super().__init__(pref_class, title=title)
        self.children = children

    def settings_element(self, parent):
        elt = super().settings_element(parent)
        for c in self.children:
            c.settings_element(elt)
        return elt

    def arrays_elements(self, parent):
        for c in self.children:
            c.arrays_elements(parent)

    def java_bindings(self):
        for c in self.children:
            yield from c.java_bindings()

class Category(Group):
    def __init__(self, title, children):
        super().__init__("PreferenceCategory", title, children)

class Screen(Group):
    def __init__(self, title, children):
        super().__init__("PreferenceScreen", title, children)

GENERATED_WARNING = "Generated by scripts/gen_prefs.py, do not edit. Run 'gradle test' to update."

def java_bindings():
    return list(chain.from_iterable( p.java_bindings() for p in preferences() ))

# res/xml/settings.xml
def gen_settings_xml():
    root = ET.Element("PreferenceScreen", attrib={
            "xmlns:android": "http://schemas.android.com/apk/res/android" })
    root.append(ET.Comment(text=" %s " % GENERATED_WARNING))
    for p in preferences():
        p.settings_element(root)
    return root

# res/values/prefs_values.xml
def gen_arrays_xml():
    root = ET.Element("resources")
    root.append(ET.Comment(text=" %s " % GENERATED_WARNING))
    for p in preferences():
        p.arrays_elements(root)
    return root

# srcs/juloo.keyboard2/ConfigPrefs.java
def gen_config_prefs_java():
    fields = []
    loads = []
    types = set()
    for o in java_bindings():
        type_ = o["type"]
        fields.append("public %s %s;" % (type_.typ, o["key"]))
        loads.append("%s = %s;" % (
                o["key"], type_.java_load(o["key"], o["default"])))
        types.add(type_)
    convs = [ t.conv_code for t in sorted(types, key=lambda t: t.typ) if t.conv_code is not None ]
    return """package juloo.keyboard2;

import android.content.SharedPreferences;

/** %(warning)s */
public class ConfigPrefs
{
  %(fields)s

  protected void load(SharedPreferences prefs)
  {
    %(loads)s
  }
%(convs)s
}
""" % {
        "warning": GENERATED_WARNING,
        "fields": "\n  ".join(fields),
        "loads": "\n    ".join(loads),
        "convs": "\n".join(convs)
        }

def write_text(path, contents):
    with open(path, "w") as out:
        out.write(contents)
    print("Generated %s" % path)

def write_xml(path, root):
    ET.indent(root)
    text = ET.tostring(root, encoding="unicode", xml_declaration=True)
    write_text(path, text + "\n")

write_xml("res/xml/settings.xml", gen_settings_xml())
write_xml("res/values/prefs_values.xml", gen_arrays_xml())
write_text("srcs/juloo.keyboard2/ConfigPrefs.java", gen_config_prefs_java())
