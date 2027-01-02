package juloo.keyboard2.dict;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import juloo.cdict.Cdict;
import juloo.keyboard2.Config;
import juloo.keyboard2.DirectBootAwarePreferences;
import juloo.keyboard2.Utils;

/** Manage and load installed dictionaries. */
public final class Dictionaries
{
  public static final String SELECTION = "selection:";

  public static SharedPreferences preferences(Context ctx)
  {
    return DirectBootAwarePreferences.get_protected_prefs(ctx, "dictionaries");
  }

  public static synchronized Dictionaries instance(Context ctx)
  {
    if (_instance == null)
    {
      // Device protected storage so the installed dictionaries are known during
      // direct boot, when credential protected storage is locked.
      _instance = new Dictionaries(ctx, preferences(ctx));
    }
    return _instance;
  }

  /** Load the given dictionary and set it as the current dictionary in
      [config]. If [name] is null, unset the current dictionary. */
  public void set_current_dictionary(Config config, String name)
  {
    config.current_dictionary_name = null;
    config.current_dictionary = null;
    config.emoji_dictionary = null;
    if (name == null)
      return;
    Cdict[] dicts = load(name);
    if (dicts == null)
      return;
    config.current_dictionary_name = name;
    config.current_dictionary = find_by_name(dicts, "main");
    config.emoji_dictionary = find_by_name(dicts, "emoji");
  }

  /** Util for finding a dictionary by name. Returns [null] if not found. */
  public static Cdict find_by_name(Cdict[] dicts, String name)
  {
    for (Cdict d : dicts)
      if (d.name.equals(name))
        return d;
    return null;
  }

  /** Load an installed dictionary. Return [null] if the requested dictionary
      is not installed or the dictionary couldn't be loaded. */
  public synchronized Cdict[] load(String dict_name)
  {
    if (_loaded_dictionaries.containsKey(dict_name))
      return _loaded_dictionaries.get(dict_name);
    Cdict[] dict = load_uncached(dict_name);
    _loaded_dictionaries.put(dict_name, dict);
    return dict;
  }

  public synchronized Set<String> get_installed()
  {
    return new HashSet<>(_installed_dictionaries);
  }

  public synchronized Set<String> get_missing(Set<String> names)
  {
    Set<String> missing = new HashSet<>(names);
    missing.removeAll(_installed_dictionaries);
    return missing;
  }

  /** The selected dictionary for the current layout. */
  public String get_selected(Config config)
  {
    return _shared_prefs.getString(dict_selection_pref_name(config), null);
  }

  /** Set the dictionary returned by [get_selected()] for the current layout. */
  public void set_selected(Config config, String dict_name)
  {
    _shared_prefs.edit()
      .putString(dict_selection_pref_name(config), dict_name)
      .apply();
  }

  public synchronized void install(String dict_name, byte[] data) throws IOException
  {
    try (FileOutputStream outp = _context.openFileOutput(dict_file_name(dict_name),
          Context.MODE_PRIVATE))
    {
      outp.write(data);
    }
    set_installed(dict_name);
  }

  /** Publish verified files together. Never replace a dictionary that was
      installed while the transfer was awaiting confirmation. */
  public synchronized Set<String> install_missing(Map<String, File> files,
      Set<String> additions) throws IOException
  {
    Set<String> missing = get_missing(files.keySet());
    if (!missing.equals(additions))
      throw new IOException("Dictionary selection changed");
    if (missing.isEmpty())
      return missing;
    Set<String> moved = new HashSet<>();
    try
    {
      for (String name : missing)
      {
        File target = get_install_location(name);
        if (target.exists() || !files.get(name).renameTo(target))
          throw new IOException("Cannot install dictionary");
        moved.add(name);
      }
      if (!set_installed(moved))
        throw new IOException("Cannot save installed dictionaries");
      return moved;
    }
    catch (IOException | RuntimeException e)
    {
      uninstall(moved);
      throw e;
    }
  }

  /** Return the absolute path used to store the dictionary with the given
      name. Return the same result whether the dictionary is installed or not. */
  public File get_install_location(String dict_name)
  {
    return _context.getFileStreamPath(dict_file_name(dict_name));
  }

  /** Declare a dictionary as installed. A dictionary file must exist at the
      path returned by [get_install_location(dict_name)]. */
  public synchronized void set_installed(String dict_name)
  {
    set_installed(Collections.singleton(dict_name));
  }

  private boolean set_installed(Set<String> names)
  {
    _installed_dictionaries.addAll(names);
    _loaded_dictionaries.keySet().removeAll(names);
    return save();
  }

  public void uninstall(String dict_name)
  {
    uninstall(Collections.singleton(dict_name));
  }

  public synchronized void uninstall(Set<String> names)
  {
    if (names.isEmpty())
      return;
    for (String name : names)
      _context.deleteFile(dict_file_name(name));
    _installed_dictionaries.removeAll(names);
    _loaded_dictionaries.keySet().removeAll(names);
    save();
  }

  /** Private */

  Context _context;
  Set<String> _installed_dictionaries;
  SharedPreferences _shared_prefs;
  Map<String, Cdict[]> _loaded_dictionaries;

  static Dictionaries _instance = null;

  static final String PREF_INSTALLED_DICTS = "installed";

  Dictionaries(Context ctx, SharedPreferences prefs)
  {
    _context = ctx;
    _installed_dictionaries = new HashSet();
    _shared_prefs = prefs;
    _loaded_dictionaries = new TreeMap<String, Cdict[]>();
    Set<String> installed = prefs.getStringSet(PREF_INSTALLED_DICTS, null);
    if (installed != null)
      _installed_dictionaries.addAll(installed);
  }

  Cdict[] load_uncached(String dict_name)
  {
    if (!_installed_dictionaries.contains(dict_name))
      return null;
    try
    {
      byte[] data = Utils.read_all_bytes(
          _context.openFileInput(dict_file_name(dict_name)));
      return Cdict.of_bytes(data);
    }
    catch (IOException e) { return null; }
    catch (Cdict.ConstructionError e) { return null; }
  }

  boolean save()
  {
    return _shared_prefs.edit()
      .putStringSet(PREF_INSTALLED_DICTS, _installed_dictionaries)
      .commit();
  }

  static String dict_file_name(String dict_name)
  {
    return dict_name + ".dict";
  }

  static String dict_selection_pref_name(Config config)
  {
    String lang_tag = (config.device_locales.default_ != null) ?
      config.device_locales.default_.lang_tag : "";
    return SELECTION + lang_tag + "-" + config.current_layout_index();
  }
}
