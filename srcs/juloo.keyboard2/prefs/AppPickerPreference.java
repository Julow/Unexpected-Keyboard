package juloo.keyboard2.prefs;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.preference.Preference;
import android.util.AttributeSet;
import android.widget.EditText;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import juloo.keyboard2.R;
import juloo.keyboard2.Utils;

/** Resolve app labels on demand. Only the user's choices are stored. */
abstract class AppPickerPreference extends Preference
{
  AppPickerPreference(Context context, AttributeSet attrs)
  {
    super(context, attrs);
  }

  abstract Set<String> configured_apps();
  abstract void pick_app(List<String> packages, Map<String, String> labels, Set<String> configured);
  abstract void select_package(String pkg);

  @Override
  protected void onClick()
  {
    Activity activity = (Activity)getContext();
    Set<String> configured = configured_apps();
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
      activity.runOnUiThread(() -> {
        if (!activity.isFinishing() && !activity.isDestroyed())
          pick_app(packages, labels, configured);
      });
    }).start();
  }

  void enter_package()
  {
    EditText input = new EditText(getContext());
    input.setSingleLine();
    input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    new AlertDialog.Builder(getContext())
      .setTitle(R.string.pref_package_name)
      .setView(input)
      .setPositiveButton(android.R.string.ok, (dialog, i) -> {
        String pkg = input.getText().toString().trim();
        if (Utils.valid_package_name(pkg))
          select_package(pkg);
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }
}
