package juloo.keyboard2;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.preference.PreferenceActivity;
import android.widget.Toast;
import juloo.keyboard2.suggestions.PersonalDictionary;
import juloo.keyboard2.suggestions.PersonalWordActivity;

public class SettingsActivity extends PreferenceActivity
{
  private static final int TRANSFER = 37;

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
    findPreference("device_transfer").setOnPreferenceClickListener(pref -> {
      startActivityForResult(new Intent(this, TransferActivity.class), TRANSFER);
      return true;
    });
    findPreference("add_vocabulary").setOnPreferenceClickListener(pref -> {
      PersonalWordActivity.show(this, null);
      return true;
    });
    findPreference("clear_vocabulary").setOnPreferenceClickListener(pref -> {
      new AlertDialog.Builder(this)
        .setMessage(R.string.clear_vocabulary_confirm)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(android.R.string.ok, (dialog, button) -> {
          if (PersonalDictionary.clear(this))
            Toast.makeText(this, R.string.clear_vocabulary_done, Toast.LENGTH_SHORT).show();
        }).show();
      return true;
    });

    boolean foldableDevice = FoldStateTracker.isFoldableDevice(this);
    findPreference("margin_bottom_portrait_unfolded").setEnabled(foldableDevice);
    findPreference("margin_bottom_landscape_unfolded").setEnabled(foldableDevice);
    findPreference("horizontal_margin_portrait_unfolded").setEnabled(foldableDevice);
    findPreference("horizontal_margin_landscape_unfolded").setEnabled(foldableDevice);
    findPreference("keyboard_height_unfolded").setEnabled(foldableDevice);
    findPreference("keyboard_height_landscape_unfolded").setEnabled(foldableDevice);
  }

  @Override protected void onActivityResult(int request, int result, Intent data)
  {
    super.onActivityResult(request, result, data);
    if (request == TRANSFER && result == RESULT_OK)
      recreate();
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
