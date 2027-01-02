package juloo.keyboard2.prefs;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.AttributeSet;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import juloo.keyboard2.DirectBootAwarePreferences;
import juloo.keyboard2.R;

public final class LearningAppsPreference extends AppPickerPreference
{
  public static final String KEY = "learning_exclusions";

  public LearningAppsPreference(Context context, AttributeSet attrs)
  {
    super(context, attrs);
  }

  public static SharedPreferences prefs(Context ctx)
  {
    return DirectBootAwarePreferences.unlocked(ctx, KEY);
  }

  public static boolean excluded(Context ctx, String pkg)
  {
    SharedPreferences p = prefs(ctx);
    return p == null || pkg == null || pkg.isEmpty()
        || p.getStringSet(KEY, Collections.emptySet()).contains(pkg);
  }

  @Override
  Set<String> configured_apps()
  {
    SharedPreferences p = prefs(getContext());
    return p == null ? Collections.emptySet() : p.getStringSet(KEY, Collections.emptySet());
  }

  @Override
  void pick_app(List<String> packages, Map<String, String> labels, Set<String> configured)
  {
    String[] entries = new String[packages.size()];
    boolean[] checked = new boolean[packages.size()];
    for (int i = 0; i < entries.length; i++)
    {
      entries[i] = labels.get(packages.get(i));
      checked[i] = configured.contains(packages.get(i));
    }
    Set<String> chosen = new HashSet<>(configured);
    new AlertDialog.Builder(getContext())
      .setTitle(R.string.pref_learning_exclusions)
      .setMultiChoiceItems(entries, checked, (dialog, i, enabled) -> {
        if (enabled)
          chosen.add(packages.get(i));
        else
          chosen.remove(packages.get(i));
      })
      .setNeutralButton(R.string.pref_package_name, (dialog, i) -> enter_package())
      .setPositiveButton(android.R.string.ok, (dialog, i) -> save(chosen))
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  @Override
  void select_package(String pkg)
  {
    Set<String> chosen = new HashSet<>(configured_apps());
    chosen.add(pkg);
    save(chosen);
  }

  private void save(Set<String> chosen)
  {
    SharedPreferences p = prefs(getContext());
    if (p != null)
      p.edit().putStringSet(KEY, chosen).apply();
  }
}
