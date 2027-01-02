package juloo.keyboard2.suggestions;

import android.content.Context;
import java.util.Arrays;
import juloo.cdict.Cdict;
import juloo.keyboard2.ComposeKey;
import juloo.keyboard2.ComposeKeyData;
import juloo.keyboard2.Config;
import juloo.keyboard2.Utils;

/** Keep track of the word being typed and provide suggestions for
    [CandidatesView]. */
public final class Suggestions
{
  Callback _callback;
  Config _config;
  boolean _enabled;
  private PersonalDictionary _personal;
  /** Never commit a prediction automatically on space. */
  public boolean manual_only;

  /** Current suggestions. The best suggestion is at index [0]. */
  public String[] suggestions = new String[MAX_COUNT];
  /** Number of suggestions at the beginning of the [suggestions] array that
      are not [null]. */
  public int count = 0;
  public String emoji_suggestion = null;
  /** Number of suggestions in [suggestions]. */
  public static final int MAX_COUNT = 3;

  public Suggestions(Callback c, Config conf)
  {
    _callback = c;
    _config = conf;
  }

  public void started()
  {
    _enabled = _config.editor_config.should_show_candidates_view;
    if (_personal != null)
      _personal.reset();
    clear();
  }

  public void finished()
  {
    _enabled = false;
    reset_learning();
    _personal = null;
    clear();
  }

  public void configure_learning(Context ctx)
  {
    reset_learning();
    _personal = use_context() ? PersonalDictionary.for_editor(ctx, _config) : null;
  }

  public void reset_learning()
  {
    if (_personal != null)
      _personal.interrupt();
  }

  public PersonalDictionary personal()
  {
    return _enabled && _config.editor_config.allows_learning(_config)
        && use_context() ? _personal : null;
  }

  public boolean use_context()
  {
    String name = _config.current_dictionary_name;
    return _config.german_model != null && _config.current_dictionary != null
        && _config.editor_config.allow_context
        && ("de".equals(name) || "de_AT".equals(name) || "de_CH".equals(name));
  }

  public void currently_typed_word(String word)
  {
    currently_typed_word(word, null);
  }

  public void currently_typed_word(String word, String context)
  {
    if (!_enabled || !_config.editor_config.should_show_candidates_view)
      return;
    clear();
    if (word.length() >= 2 && _config.current_dictionary != null)
      query_suggestions(word);
    if (context != null && use_context())
    {
      String first = suggestions[0];
      count = _config.german_model.complete(context, word, _config.current_dictionary,
          suggestions, count, MAX_COUNT, personal());
      manual_only = count > 0 && !suggestions[0].equals(first);
    }
    _callback.set_suggestions(this);
  }

  void clear()
  {
    manual_only = false;
    count = 0;
    Arrays.fill(suggestions, null);
    emoji_suggestion = null;
  }

  int query_suggestions(String word)
  {
    Cdict dict = _config.current_dictionary;
    boolean first_char_upper = Character.isUpperCase(word.charAt(0));
    word = apply_substitutions(word);
    Cdict.Result r = dict.find(word);
    int i = 0;
    if (r.found)
      suggestions[i++] = dict.word(r.index);
    int[] suffixes = dict.suffixes(r, MAX_COUNT);
    // Disable distance search for small words
    int[] dist = (word.length() < 3 || i + 1 >= MAX_COUNT) ? NO_RESULTS :
      dict.distance(word, 1, MAX_COUNT);
    for (int j = 0; j < MAX_COUNT && i < MAX_COUNT; j++)
    {
      if (suffixes.length > j)
        suggestions[i++] = dict.word(suffixes[j]);
      if (dist.length > j && i < MAX_COUNT)
        suggestions[i++] = dict.word(dist[j]);
    }
    if (first_char_upper)
      capitalize_results(suggestions, i);
    emoji_suggestion = query_emoji(word); // word with substitutions applied
    count = i;
    return i;
  }

  static void capitalize_results(String[] s, int count)
  {
    // TODO: Use the dictionary locale
    for (int i = 0; i < count; i++)
      s[i] = Utils.capitalize_string(s[i]);
  }

  String query_emoji(String word)
  {
    Cdict dict = _config.emoji_dictionary;
    // Disable emoji suggestion for short words
    if (dict == null || word.length() < 3)
      return null;
    Cdict.Result r = dict.find(word);
    if (r.found)
      return dict.word(r.index);
    int[] s = dict.suffixes(r, 1);
    if (s.length > 0)
      return dict.word(s[0]);
    return null;
  }

  /** Apply the same substitutions that were used when building the
      dictionaries to find word aliases. This catches missing diacritics for
      example. */
  String apply_substitutions(String w)
  {
    StringBuilder b = new StringBuilder(w);
    int len = w.length();
    for (int i = 0; i < len; i++)
    {
      char r =
        ComposeKey.transform_char(ComposeKeyData.substitutions, b.charAt(i));
      if (r != 0) b.setCharAt(i, r);
    }
    return b.toString();
  }

  static final int[] NO_RESULTS = new int[0];

  public static interface Callback
  {
    public void set_suggestions(Suggestions suggestions);
  }
}
