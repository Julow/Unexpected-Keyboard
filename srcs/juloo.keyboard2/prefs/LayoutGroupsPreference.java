package juloo.keyboard2.prefs;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.AttributeSet;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import juloo.keyboard2.DirectBootAwarePreferences;
import juloo.keyboard2.LayoutGroups;
import juloo.keyboard2.R;

/** App labels are only queried when opening the picker. Store package names
    and layout positions, never the list of installed applications. */
public class LayoutGroupsPreference extends AppPickerPreference
{
  public LayoutGroupsPreference(Context context, AttributeSet attrs)
  {
    super(context, attrs);
    setKey(LayoutGroups.KEY);
  }

  private Set<String> rules()
  {
    return read(getSharedPreferences());
  }

  /** Manual choices can identify apps without an explicit rule. Keep them
      out of direct boot storage and device backups. */
  public static SharedPreferences selections(Context context)
  {
    return DirectBootAwarePreferences.unlocked(context, "layout_selections");
  }

  public static Set<String> read(SharedPreferences prefs)
  {
    return prefs == null ? Collections.emptySet()
        : prefs.getStringSet(LayoutGroups.KEY, Collections.emptySet());
  }

  public static void write(SharedPreferences prefs, Set<String> entries)
  {
    if (prefs != null)
      prefs.edit().putStringSet(LayoutGroups.KEY, entries).apply();
  }

  @Override
  Set<String> configured_apps()
  {
    return LayoutGroups.configured_apps(rules());
  }

  @Override
  void pick_app(List<String> packages, Map<String, String> labels, Set<String> configured)
  {
    packages.add(0, LayoutGroups.DEFAULT);
    labels.put(LayoutGroups.DEFAULT, getContext().getString(R.string.pref_other_apps));
    String[] entries = new String[packages.size()];
    for (int i = 0; i < entries.length; i++)
    {
      String pkg = packages.get(i);
      entries[i] = (configured.contains(pkg) ? "✓ " : "") + labels.get(pkg);
    }
    new AlertDialog.Builder(getContext())
      .setTitle(R.string.pref_layout_groups)
      .setItems(entries, (dialog, i) -> select_package(packages.get(i)))
      .setNeutralButton(R.string.pref_package_name, (dialog, i) -> enter_package())
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  @Override
  void select_package(String pkg)
  {
    LayoutsPreference layouts = (LayoutsPreference)getPreferenceManager()
        .findPreference(LayoutsPreference.KEY);
    int count = layouts._values.size();
    String[] entries = new String[count];
    boolean[] checked = new boolean[count];
    Set<String> rules = rules();
    for (int i = 0; i < count; i++)
    {
      entries[i] = layouts.label_of_value(layouts._values.get(i), i);
      checked[i] = rules.contains(LayoutGroups.member(pkg, i));
    }
    new AlertDialog.Builder(getContext())
      .setTitle(pkg.isEmpty() ? getContext().getString(R.string.pref_other_apps) : pkg)
      .setMultiChoiceItems(entries, checked, (dialog, i, value) -> checked[i] = value)
      .setPositiveButton(android.R.string.ok, (dialog, i) -> save(pkg, checked))
      .setNeutralButton(R.string.pref_clear_layout_group, (dialog, i) -> save(pkg, new boolean[0]))
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  private void save(String pkg, boolean[] checked)
  {
    Set<String> previous = rules();
    Set<String> updated = LayoutGroups.without(previous, pkg);
    for (int i = 0; i < checked.length; i++)
      if (checked[i])
        updated.add(LayoutGroups.member(pkg, i));
    if (!updated.equals(previous) && shouldPersist())
    {
      write(getSharedPreferences(), updated);
      SharedPreferences prefs = selections(getContext());
      write(prefs, LayoutGroups.reset_rule(read(prefs), pkg, updated));
    }
  }
}
