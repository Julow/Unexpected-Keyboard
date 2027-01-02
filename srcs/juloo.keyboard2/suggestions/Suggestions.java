package juloo.keyboard2.suggestions;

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
    clear();
  }

  public void currently_typed_word(String word)
  {
    if (!_enabled)
      return;
    // Split layouts read slots directly, including those past the new count.
    if (word.length() < 2 || _config.current_dictionary == null)
      clear();
    else
      query_suggestions(word);
    _callback.set_suggestions(this);
  }

  void clear()
  {
    count = 0;
    Arrays.fill(suggestions, null);
    emoji_suggestion = null;
  }

  int query_suggestions(String word)
  {
    Cdict dict = _config.current_dictionary;
    boolean first_char_upper = Character.isUpperCase(word.codePointAt(0));
    word = apply_substitutions(word);
    Cdict.Result r = dict.find(word);
    // Leave room for aliases and only look for typos in unrecognized words.
    int fetch = 2 * MAX_COUNT;
    int[] suffixes = dict.suffixes(r, fetch);
    // Cdict returns completions in decreasing frequency order.
    int common = 0;
    if (r.found && !first_char_upper && suffixes.length > 0)
    {
      int freq = dict.freq(r.index);
      while (common < suffixes.length && dict.freq(suffixes[common]) >= freq)
        common++;
    }
    rank(dict::word, r.found ? r.index : -1, suffixes, common, first_char_upper);
    if (!r.found && word.length() >= 3 && count < MAX_COUNT)
    {
      int[] corrections = dict.distance(word, 1, fetch);
      add_matches(dict::word, corrections, corrections.length, first_char_upper);
    }
    emoji_suggestion = query_emoji(word); // word with substitutions applied
    return count;
  }

  /** Resolve dictionary aliases only as far as needed to fill the slots. */
  interface WordLookup { String word(int index); }

  void rank(WordLookup words, int exact, int[] suffixes, int common, boolean capitalize)
  {
    clear();
    if (exact >= 0)
      add_word(words.word(exact), capitalize);
    // For a lowercase match, keep capitalized completions at least as
    // frequent as the word itself ("screen" -> "Screenshot").
    boolean lowercase = exact >= 0 && Character.isLowerCase(suggestions[0].codePointAt(0));
    add_matches(words, suffixes, lowercase ? common : suffixes.length, capitalize);
  }

  void add_matches(WordLookup words, int[] matches, int allow_uppercase, boolean capitalize)
  {
    for (int i = 0; count < MAX_COUNT && i < matches.length; i++)
    {
      String word = words.word(matches[i]);
      if (i < allow_uppercase || !Character.isUpperCase(word.codePointAt(0)))
        add_word(word, capitalize);
    }
  }

  private void add_word(String word, boolean capitalize)
  {
    if (capitalize)
      word = Utils.capitalize_string(word);
    for (int i = 0; i < count; i++)
      if (word.equals(suggestions[i]))
        return;
    suggestions[count++] = word;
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

  public static interface Callback
  {
    public void set_suggestions(Suggestions suggestions);
  }
}
