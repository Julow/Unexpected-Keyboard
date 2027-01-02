package juloo.keyboard2;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Groups contain positions in the user's layout list. The empty package
    stands for apps without a rule. Never change the saved keyboard position
    when cycling through an app's own layouts. */
public final class LayoutGroups
{
  public static final String KEY = "layout_groups";
  public static final String DEFAULT = "";
  private static final String WIDE = ":wide";
  private static final String NARROW = ":narrow";

  private String _selection_key;
  private List<Integer> _group = Collections.emptyList();
  private int _selected = -1;
  private Set<String> _selections = Collections.emptySet();

  public static String member(String app, int index)
  {
    return app + ":" + index;
  }

  /** Only a rule can target all other apps. Remembered choices belong to
      a specific package and one screen width class. */
  static boolean valid_assignment_key(String key, boolean remembered)
  {
    if (!remembered)
      return key.isEmpty() || Utils.valid_package_name(key);
    return (key.endsWith(WIDE) || key.endsWith(NARROW))
        && Utils.valid_package_name(key.substring(0, key.lastIndexOf(':')));
  }

  public static List<Integer> members(Set<String> rules, String app, int count)
  {
    if (rules.isEmpty())
      return Collections.emptyList();
    List<Integer> result = new ArrayList<>();
    for (int i = 0; i < count; i++)
      if (rules.contains(member(app, i)))
        result.add(i);
    return result;
  }

  /** SharedPreferences owns the original set. Only edit a fresh copy. */
  public static Set<String> without(Set<String> entries, String key)
  {
    Set<String> result = new HashSet<>();
    String prefix = key + ":";
    for (String entry : entries)
      if (!entry.startsWith(prefix))
        result.add(entry);
    return result;
  }

  private static String package_name(String entry)
  {
    int sep = entry.indexOf(':');
    return sep > 0 ? entry.substring(0, sep) : DEFAULT;
  }

  public static Set<String> configured_apps(Set<String> rules)
  {
    Set<String> apps = new HashSet<>();
    for (String rule : rules)
      apps.add(package_name(rule));
    return apps;
  }

  /** A change to the default rule only affects apps using that rule. */
  public static Set<String> reset_rule(Set<String> selections, String app, Set<String> rules)
  {
    if (!app.isEmpty())
      return without(selections, app);
    Set<String> configured = configured_apps(rules);
    Set<String> result = new HashSet<>();
    for (String entry : selections)
      if (configured.contains(package_name(entry)))
        result.add(entry);
    return result;
  }

  /** Both rules and remembered selections end in a layout index. */
  public static Set<String> remove_layout(Set<String> rules, int index)
  {
    Set<String> result = new HashSet<>();
    for (String rule : rules)
    {
      int sep = rule.lastIndexOf(':');
      if (sep < 0)
        continue;
      try
      {
        int i = Integer.parseInt(rule.substring(sep + 1));
        if (i != index)
          result.add(member(rule.substring(0, sep), i > index ? i - 1 : i));
      }
      catch (NumberFormatException ignored) {}
    }
    return result;
  }

  public void refresh(Set<String> rules, String app, int count, boolean wide,
      Set<String> selections)
  {
    _selections = selections;
    refresh(rules, app, count, wide);
  }

  public void refresh(Set<String> rules, String app, int count, boolean wide)
  {
    if (app == null)
      app = DEFAULT;
    _selection_key = app.isEmpty() ? null : app + (wide ? WIDE : NARROW);
    _group = members(rules, app, count);
    boolean explicit = !_group.isEmpty() && !app.isEmpty();
    if (_group.isEmpty() && !app.isEmpty())
      _group = members(rules, DEFAULT, count);
    _selected = (explicit || _group.size() == 1) ? _group.get(0) : -1;
    // Sharing a rule does not mean sharing a manual choice. Single-layout
    // rules only set the initial layout, so a manual choice can be outside it.
    if (_selection_key != null)
      for (int i : members(_selections, _selection_key, count))
        if (_group.size() < 2 || _group.contains(i))
        {
          _selected = i;
          break;
        }
  }

  public int current(int saved)
  {
    if (_selected >= 0)
      return _selected;
    return (_group.isEmpty() || _group.contains(saved)) ? saved : _group.get(0);
  }

  /** A single layout selects the starting layout, leaving manual switching
      available. Two or more restrict cycling to the selected layouts. */
  public int next(int current, int delta, int count)
  {
    int size = _group.size();
    if (size < 2)
      return (current + delta + count) % count;
    return _group.get((_group.indexOf(current) + delta + size) % size);
  }

  public boolean select_for_app(int index)
  {
    if (_selection_key == null)
      return false;
    _selections = without(_selections, _selection_key);
    _selections.add(member(_selection_key, index));
    _selected = index;
    return true;
  }

  public Set<String> selections() { return _selections; }
}
