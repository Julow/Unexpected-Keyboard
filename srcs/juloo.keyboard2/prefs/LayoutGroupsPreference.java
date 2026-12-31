package juloo.keyboard2.prefs;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.UserManager;
import android.preference.Preference;
import android.util.AttributeSet;
import android.widget.EditText;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import juloo.keyboard2.LayoutGroups;
import juloo.keyboard2.R;

/** App labels are only queried when opening the picker. Store package names
    and layout positions, never the list of installed applications. */
public class LayoutGroupsPreference extends Preference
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
    if (Build.VERSION.SDK_INT >= 24 && !context.getSystemService(UserManager.class).isUserUnlocked())
      return null;
    return context.getSharedPreferences("layout_selections", Context.MODE_PRIVATE);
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
  protected void onClick()
  {
    Activity activity = (Activity)getContext();
    Set<String> configured = LayoutGroups.configured_apps(rules());
    new Thread(() -> {
      PackageManager pm = activity.getPackageManager();
      Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
      Map<String, String> labels = new HashMap<>();
      // Keep rules editable even if the package is no longer installed.
      for (String pkg : configured)
        if (!pkg.isEmpty())
          labels.put(pkg, pkg);
      for (ResolveInfo app : pm.queryIntentActivities(intent, 0))
      {
        String pkg = app.activityInfo.packageName;
        labels.put(pkg, app.loadLabel(pm) + "\n" + pkg);
      }
      List<String> packages = new ArrayList<>(labels.keySet());
      Collections.sort(packages, (a, b) -> {
        if (configured.contains(a) != configured.contains(b))
          return configured.contains(a) ? -1 : 1;
        return labels.get(a).compareToIgnoreCase(labels.get(b));
      });
      packages.add(0, LayoutGroups.DEFAULT);
      labels.put(LayoutGroups.DEFAULT, activity.getString(R.string.pref_other_apps));
      activity.runOnUiThread(() -> {
        if (!activity.isFinishing() && !activity.isDestroyed())
          pick_app(packages, labels, configured);
      });
    }).start();
  }

  private void pick_app(List<String> packages, Map<String, String> labels, Set<String> configured)
  {
    String[] entries = new String[packages.size()];
    for (int i = 0; i < entries.length; i++)
    {
      String pkg = packages.get(i);
      entries[i] = (configured.contains(pkg) ? "✓ " : "") + labels.get(pkg);
    }
    new AlertDialog.Builder(getContext())
      .setTitle(R.string.pref_layout_groups)
      .setItems(entries, (dialog, i) -> pick_layouts(packages.get(i)))
      .setNeutralButton(R.string.pref_package_name, (dialog, i) -> enter_package())
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  private void enter_package()
  {
    EditText input = new EditText(getContext());
    input.setSingleLine();
    new AlertDialog.Builder(getContext())
      .setTitle(R.string.pref_package_name)
      .setView(input)
      .setPositiveButton(android.R.string.ok, (dialog, i) -> {
        String pkg = input.getText().toString().trim();
        if (!pkg.isEmpty() && !pkg.contains(":"))
          pick_layouts(pkg);
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  private void pick_layouts(String pkg)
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
