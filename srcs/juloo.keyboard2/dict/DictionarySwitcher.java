package juloo.keyboard2.dict;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.inputmethodservice.InputMethodService;
import android.widget.ArrayAdapter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import juloo.keyboard2.*;

public final class DictionarySwitcher
{
  InputMethodService _ims;
  Dictionaries _dicts;
  SupportedDictionaries _sd;
  Callback _callback;
  /** The current dictionary or group of dictionaries. Might be [null]. */
  String _current;

  public DictionarySwitcher(InputMethodService ims, Dictionaries dicts,
      String current, Callback callback)
  {
    _ims = ims;
    _dicts = dicts;
    _current = current;
    _sd = SupportedDictionaries.get(ims.getResources());
    _callback = callback;
  }

  public void choose()
  {
    final List<String> dict_names = installed_sorted();
    List<String> labels = new ArrayList<String>();
    for (String name : dict_names)
      labels.add(_sd.get_display_name(name));
    ArrayAdapter adapter =
      new ArrayAdapter(_ims, android.R.layout.simple_list_item_1, labels);
    AlertDialog dialog = new AlertDialog.Builder(_ims)
      .setTitle(R.string.dictionary_switcher_title)
      .setAdapter(adapter, new DialogInterface.OnClickListener(){
        public void onClick(DialogInterface _d, int which)
        {
          _callback.on_change_dictionary(dict_names.get(which));
        }
      })
      .setPositiveButton(R.string.launcher_button_dictionaries,
        new DialogInterface.OnClickListener(){
          public void onClick(DialogInterface _d, int _which)
          {
            _callback.launch_dictionaries_activity();
          }
        })
      .setNegativeButton(android.R.string.cancel, null)
      .setNeutralButton(R.string.dictionary_switcher_multilingual,
        new DialogInterface.OnClickListener(){
          public void onClick(DialogInterface _d, int _which)
          {
            choose_group();
          }
        })
      .create();
    Utils.show_dialog_on_ime(dialog, _ims);
  }

  /** Choose several dictionaries to be used at the same time. */
  public void choose_group()
  {
    final List<String> dict_names = installed_sorted();
    final List<String> current = (_current == null) ? new ArrayList<String>()
      : Dictionaries.names_of_group(_current);
    int n = dict_names.size();
    String[] labels = new String[n];
    final boolean[] checked = new boolean[n];
    for (int i = 0; i < n; i++)
    {
      labels[i] = _sd.get_display_name(dict_names.get(i));
      checked[i] = current.contains(dict_names.get(i));
    }
    AlertDialog dialog = new AlertDialog.Builder(_ims)
      .setTitle(R.string.dictionary_switcher_multilingual_title)
      .setMultiChoiceItems(labels, checked,
        new DialogInterface.OnMultiChoiceClickListener(){
          public void onClick(DialogInterface _d, int which, boolean is_checked)
          {
            checked[which] = is_checked;
          }
        })
      .setPositiveButton(android.R.string.ok,
        new DialogInterface.OnClickListener(){
          public void onClick(DialogInterface _d, int _which)
          {
            // Keep the order of the current group, which starts with the
            // primary dictionary, and add the new ones after.
            List<String> group = new ArrayList<String>();
            for (String name : current)
            {
              int i = dict_names.indexOf(name);
              if (i >= 0 && checked[i])
                group.add(name);
            }
            for (int i = 0; i < checked.length; i++)
              if (checked[i] && !group.contains(dict_names.get(i)))
                group.add(dict_names.get(i));
            if (!group.isEmpty())
              _callback.on_change_dictionary(
                  Dictionaries.group_of_names(group));
          }
        })
      .setNegativeButton(android.R.string.cancel, null)
      .create();
    Utils.show_dialog_on_ime(dialog, _ims);
  }

  List<String> installed_sorted()
  {
    List<String> names = new ArrayList<String>(_dicts.get_installed());
    Collections.sort(names);
    return names;
  }

  public interface Callback
  {
    /** Called when the user switches dictionary. */
    public void on_change_dictionary(String dict_name);
    /** Open the dictionaries activity */
    public void launch_dictionaries_activity();
  }
}
