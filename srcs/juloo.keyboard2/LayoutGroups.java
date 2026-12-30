package juloo.keyboard2;

import java.util.ArrayList;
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

  private String _app = DEFAULT;
  private List<Integer> _group = new ArrayList<>();
  private int _selected = -1;
  private boolean _wide;

  public static String member(String app, int index)
  {
    return app + ":" + index;
  }

  public static List<Integer> members(Set<String> rules, String app, int count)
  {
    List<Integer> result = new ArrayList<>();
    if (!rules.isEmpty())
      for (int i = 0; i < count; i++)
        if (rules.contains(member(app, i)))
          result.add(i);
    return result;
  }

  /** Keep associations with later layouts when an earlier one is deleted. */
  public static Set<String> remove_layout(Set<String> rules, int index)
  {
    Set<String> result = new HashSet<>();
    for (String rule : rules)
    {
      int sep = rule.indexOf(':');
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

  public void refresh(Set<String> rules, String app, int count, boolean wide)
  {
    if (app == null)
      app = DEFAULT;
    List<Integer> group = members(rules, app, count);
    if (group.isEmpty() && !app.isEmpty())
    {
      app = DEFAULT;
      group = members(rules, DEFAULT, count);
    }
    // Restarts and focus changes within one app keep a manual selection.
    if (!_app.equals(app) || !_group.equals(group) || _wide != wide ||
        _selected >= count)
      _selected = (app.isEmpty() && group.size() != 1) ? -1 : group.get(0);
    _app = app;
    _group = group;
    _wide = wide;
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
    if (_selected < 0)
      return false;
    _selected = index;
    return true;
  }
}
