package juloo.keyboard2;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.preference.Preference;
import android.preference.PreferenceActivity;
import android.preference.PreferenceManager;
import juloo.keyboard2.dict.PersonalDictionaryActivity;

public class SettingsActivity extends PreferenceActivity
{
  @Override
  public void onCreate(Bundle savedInstanceState)
  {
    super.onCreate(savedInstanceState);
    // The preferences can't be read when in direct-boot mode. Avoid crashing
    // and don't allow changing the settings.
    // Run the config migration on this prefs as it might be different from the
    // one used by the keyboard, which have been migrated.
    try
    {
      Config.migrate(getPreferenceManager().getSharedPreferences());
    }
    catch (Exception _e) { fallbackEncrypted(); return; }
    addPreferencesFromResource(R.xml.settings);

    findPreference("pref_personal_dictionary").setOnPreferenceClickListener(
        new Preference.OnPreferenceClickListener()
        {
          @Override
          public boolean onPreferenceClick(Preference preference)
          {
            startActivity(new Intent(SettingsActivity.this,
                  PersonalDictionaryActivity.class));
            return true;
          }
        });

    findPreference("pref_debug_log").setOnPreferenceClickListener(
        new Preference.OnPreferenceClickListener()
        {
          @Override
          public boolean onPreferenceClick(Preference preference)
          {
            show_debug_log();
            return true;
          }
        });

    boolean foldableDevice = FoldStateTracker.isFoldableDevice(this);
    findPreference("margin_bottom_portrait_unfolded").setEnabled(foldableDevice);
    findPreference("margin_bottom_landscape_unfolded").setEnabled(foldableDevice);
    findPreference("horizontal_margin_portrait_unfolded").setEnabled(foldableDevice);
    findPreference("horizontal_margin_landscape_unfolded").setEnabled(foldableDevice);
    findPreference("keyboard_height_unfolded").setEnabled(foldableDevice);
    findPreference("keyboard_height_landscape_unfolded").setEnabled(foldableDevice);
  }

  /** Longer logs are cut from the start when shared, to fit in an intent. */
  static final int MAX_SHARED_LOG = 100 * 1024;

  void show_debug_log()
  {
    String log = Logs.read_persistent_log(this);
    if (log.length() > MAX_SHARED_LOG)
      log = log.substring(log.length() - MAX_SHARED_LOG);
    final String text = log;
    AlertDialog.Builder b = new AlertDialog.Builder(this)
      .setTitle(R.string.pref_debug_log_title)
      .setNegativeButton(android.R.string.cancel, null);
    if (text.isEmpty())
    {
      b.setMessage(R.string.debug_log_empty).show();
      return;
    }
    // Most recent events first.
    String tail = text.substring(Math.max(0, text.length() - 4000));
    b.setMessage(tail)
      .setPositiveButton(R.string.debug_log_share,
          new DialogInterface.OnClickListener()
          {
            public void onClick(DialogInterface _d, int _w)
            {
              Intent i = new Intent(Intent.ACTION_SEND);
              i.setType("text/plain");
              i.putExtra(Intent.EXTRA_SUBJECT, "Unexpected Keyboard debug log");
              i.putExtra(Intent.EXTRA_TEXT, text);
              startActivity(Intent.createChooser(i, null));
            }
          })
      .setNeutralButton(R.string.debug_log_clear,
          new DialogInterface.OnClickListener()
          {
            public void onClick(DialogInterface _d, int _w)
            {
              Logs.clear_persistent_log(SettingsActivity.this);
            }
          })
      .show();
  }

  void fallbackEncrypted()
  {
    // Can't communicate with the user here.
    finish();
  }

  protected void onStop()
  {
    DirectBootAwarePreferences
      .copy_preferences_to_protected_storage(this,
          getPreferenceManager().getSharedPreferences());
    super.onStop();
  }
}
