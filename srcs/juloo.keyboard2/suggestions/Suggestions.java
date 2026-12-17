package juloo.keyboard2.suggestions;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import juloo.cdict.Cdict;
import juloo.keyboard2.dict.Dictionaries;
import juloo.keyboard2.Config;
import juloo.keyboard2.ComposeKey;
import juloo.keyboard2.ComposeKeyData;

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
    if (word.length() < 2 || _config.current_dictionary == null)
      clear();
    else
      query_suggestions(word);
    _callback.set_suggestions(this);
  }

  void clear()
  {
    count = 0;
    for (int i = 0; i < MAX_COUNT; i++)
      suggestions[i] = null;
    emoji_suggestion = null;
  }

  int query_suggestions(String word)
  {
    Cdict[] dicts = _config.current_dictionaries;
    int n = dicts.length;
    boolean first_char_upper = Character.isUpperCase(word.charAt(0));
    word = apply_substitutions(word);
    int[][] exact = new int[n][];
    int[][] suffixes = new int[n][];
    int exact_count = 0;
    for (int d = 0; d < n; d++)
    {
      Cdict.Result r = dicts[d].find(word);
      exact[d] = r.found ? new int[]{ r.index } : NO_RESULTS;
      exact_count += exact[d].length;
      suffixes[d] = dicts[d].suffixes(r, MAX_COUNT);
    }
    // Disable distance search for small words
    boolean no_dist = word.length() < 3 || exact_count + 1 >= MAX_COUNT;
    int[][] dist = new int[n][];
    for (int d = 0; d < n; d++)
      dist[d] = no_dist ? NO_RESULTS : dicts[d].distance(word, 1, MAX_COUNT);
    // The typed word is a known word in any of the dictionaries: keep it
    // first.
    int i = 0;
    for (String w : merge_by_freq(dicts, exact))
      i = add_suggestion(w, i);
    List<String> sfx = merge_by_freq(dicts, suffixes);
    List<String> dst = merge_by_freq(dicts, dist);
    for (int j = 0; i < MAX_COUNT && (j < sfx.size() || j < dst.size()); j++)
    {
      if (sfx.size() > j)
        i = add_suggestion(sfx.get(j), i);
      if (dst.size() > j && i < MAX_COUNT)
        i = add_suggestion(dst.get(j), i);
    }
    if (first_char_upper)
      capitalize_results(suggestions, i);
    emoji_suggestion = query_emoji(word); // word with substitutions applied
    count = i;
    return i;
  }

  /** Merge the results obtained from several dictionaries into a list of
      words. The order of the results of each dictionary is kept and the more
      frequent words are picked first. In case of equal frequencies, the
      earlier dictionaries are preferred. */
  static List<String> merge_by_freq(Cdict[] dicts, int[][] results)
  {
    int n = dicts.length;
    if (n == 1) // Fast path
    {
      List<String> ws = new ArrayList<String>(results[0].length);
      for (int idx : results[0])
        ws.add(dicts[0].word(idx));
      return ws;
    }
    int[] pos = new int[n];
    List<String> ws = new ArrayList<String>();
    while (true)
    {
      int best = -1;
      int best_freq = -1;
      for (int d = 0; d < n; d++)
      {
        if (pos[d] >= results[d].length)
          continue;
        int f = dicts[d].freq(results[d][pos[d]]);
        if (f > best_freq)
        {
          best = d;
          best_freq = f;
        }
      }
      if (best < 0)
        return ws;
      ws.add(dicts[best].word(results[best][pos[best]]));
      pos[best]++;
    }
  }

  /** Add [w] at index [i] in [suggestions] unless it's already present or
      [suggestions] is full. Returns the next index. */
  int add_suggestion(String w, int i)
  {
    if (i >= MAX_COUNT)
      return i;
    for (int j = 0; j < i; j++)
      if (suggestions[j].equals(w))
        return i;
    suggestions[i] = w;
    return i + 1;
  }

  static void capitalize_results(String[] s, int count)
  {
    for (int i = 0; i < count; i++)
      s[i] = s[i].substring(0, 1).toUpperCase() + s[i].substring(1);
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
