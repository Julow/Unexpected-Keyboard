package juloo.keyboard2.suggestions;

import android.content.Context;
import java.util.Arrays;
import java.util.Locale;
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
  public static final int MAX_COUNT = 6;

  /** complete_first, complete_second and complete_third also work when the
      corresponding keys are hidden. */
  private static final int SHORTCUT_COUNT = 3;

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
    _callback.set_suggestions(this);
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
    int limit = Math.max(SHORTCUT_COUNT, _config.suggestion_count());
    boolean german = context != null && use_context();
    int tail = german ? word.lastIndexOf('-') + 1 : 0;
    if (word.length() - tail < 2 || _config.current_dictionary == null)
      clear();
    else
    {
      query_suggestions(word.substring(tail), limit);
      if (tail > 0)
        restore_prefix(word.substring(0, tail));
    }
    if (german)
    {
      String first = suggestions[0];
      count = _config.german_model.complete(context, word, _config.current_dictionary,
          suggestions, count, limit, personal());
      manual_only = count > 0 && (tail > 0 || !suggestions[0].equals(first));
    }
    _callback.set_suggestions(this);
  }

  /** A completion replaces the whole compound, including earlier components. */
  void restore_prefix(String prefix)
  {
    for (int i = 0; i < count; i++)
      suggestions[i] = prefix + suggestions[i];
    emoji_suggestion = null;
  }

  void clear()
  {
    manual_only = false;
    count = 0;
    Arrays.fill(suggestions, null);
    emoji_suggestion = null;
  }

  private void query_suggestions(String word, int limit)
  {
    Cdict dict = _config.current_dictionary;
    WordLookup words = dict::word;
    boolean first_char_upper = Character.isUpperCase(word.codePointAt(0));
    String alias = apply_substitutions(word);
    String prefix = lookup_prefix(word, alias);
    boolean accented = !prefix.equals(alias);
    Cdict.Result r = dict.find(prefix);
    // Leave room for aliases and only look for typos in unrecognized words.
    int fetch = 2 * limit;
    int[] suffixes = dict.suffixes(r, fetch);
    int exact = r.found ? matching_index(words, r.index, r.range, word) : -1;
    if (accented)
    {
      // Literal dictionary keys are case sensitive. Include nouns such as
      // "Änderung" even when the user types a lowercase prefix.
      String upper = Utils.capitalize_string(prefix);
      if (!upper.equals(prefix))
      {
        Cdict.Result capital = dict.find(upper);
        if (capital.found && (exact < 0 || first_char_upper))
          exact = capital.index;
        int[] caps = dict.suffixes(capital, fetch);
        suffixes = first_char_upper ? merge_suffixes(dict, caps, suffixes, fetch)
                                    : merge_suffixes(dict, suffixes, caps, fetch);
      }
    }
    // Cdict returns completions in decreasing frequency order.
    int common = 0;
    if (exact >= 0 && !first_char_upper && suffixes.length > 0)
    {
      int freq = dict.freq(exact);
      while (common < suffixes.length && dict.freq(suffixes[common]) >= freq)
        common++;
    }
    rank(words, exact, suffixes, common, first_char_upper, limit);
    // Don't turn an unlisted spelling into an unrelated correction when
    // the dictionary already recognizes the unaccented form.
    if (exact < 0 && word.length() >= 3 && count < SHORTCUT_COUNT &&
        (!accented || (count == 0 && !dict.find(alias).found)))
    {
      int[] corrections = dict.distance(prefix, 1, fetch);
      add_matches(words, corrections, corrections.length, first_char_upper, limit);
    }
    emoji_suggestion = query_emoji(alias);
  }

  /** Resolve dictionary aliases only as far as needed to fill the slots. */
  interface WordLookup { String word(int index); }

  /** Allow aliases to supply missing accents, but keep explicit ones. */
  static String lookup_prefix(String word, String alias)
  {
    return alias.equalsIgnoreCase(word) ? alias : word.toLowerCase(Locale.ROOT);
  }

  /** Several spellings may share a key, e.g. "schon" and "schön". */
  static int matching_index(WordLookup words, int first, int range, String typed)
  {
    if (range <= 1)
      return first;
    int best = first;
    for (int i = first; i < first + range; i++)
    {
      String word = words.word(i);
      if (word.equals(typed))
        return i;
      if (word.equalsIgnoreCase(typed))
        best = i;
    }
    return best;
  }

  /** Merge two frequency-ordered lists, preferring the typed case on ties. */
  private static int[] merge_suffixes(Cdict dict, int[] a, int[] b, int limit)
  {
    if (a.length == 0) return b;
    if (b.length == 0) return a;
    int[] result = new int[Math.min(limit, a.length + b.length)];
    int i = 0, j = 0;
    for (int k = 0; k < result.length; k++)
      if (j == b.length || (i < a.length && dict.freq(a[i]) >= dict.freq(b[j])))
        result[k] = a[i++];
      else
        result[k] = b[j++];
    return result;
  }

  void rank(WordLookup words, int exact, int[] suffixes, int common, boolean capitalize, int limit)
  {
    clear();
    if (exact >= 0)
      add_word(words.word(exact), capitalize);
    // For a lowercase match, keep capitalized completions at least as
    // frequent as the word itself ("screen" -> "Screenshot").
    boolean lowercase = exact >= 0 && Character.isLowerCase(suggestions[0].codePointAt(0));
    add_matches(words, suffixes, lowercase ? common : suffixes.length, capitalize, limit);
  }

  void add_matches(WordLookup words, int[] matches, int allow_uppercase, boolean capitalize, int limit)
  {
    for (int i = 0; count < limit && i < matches.length; i++)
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
