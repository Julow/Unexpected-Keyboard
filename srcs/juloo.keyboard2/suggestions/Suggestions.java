package juloo.keyboard2.suggestions;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import juloo.cdict.Cdict;
import juloo.keyboard2.dict.Dictionaries;
import juloo.keyboard2.dict.PersonalDictionary;
import juloo.keyboard2.Config;
import juloo.keyboard2.ComposeKey;
import juloo.keyboard2.ComposeKeyData;
import juloo.keyboard2.KeyValue;
import juloo.keyboard2.KeyboardData;
import juloo.keyboard2.Logs;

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
  /** What the space bar should replace the typed word with, or [null] to
      leave it as typed. */
  public String autocorrect = null;
  /** Number of suggestions in [suggestions], shown [PAGE_SIZE] at a time. */
  public static final int MAX_COUNT = 9;
  public static final int PAGE_SIZE = 3;
  /** Number of close words considered for autocorrect. */
  static final int CORRECTION_CANDIDATES = 8;
  /** Longer words are not corrected letter by letter, to stay fast. */
  static final int MAX_EDITED_LENGTH = 20;
  /** Suggestion queries taking longer are written to the debug log. */
  static final long SLOW_QUERY_MS = 150;
  /** Time the search for corrections may take on each key press. */
  static final long TYPING_BUDGET_MS = 15;
  /** Pause in the typing after which the search continues. */
  static final long IDLE_DELAY_MS = 250;
  /** Length of each step of the search continued in the background. */
  static final long SLICE_MS = 10;
  static final String DEFAULT_ALPHABET = "abcdefghijklmnopqrstuvwxyz";
  /** The dictionary builder stores the frequency of the most frequent words
      of a language as 0 (the 4-bit cluster number 16 wraps around), the same
      as the rarest words. These are the English words it affects. */
  static final Set<String> TOP_WORDS_STORED_AS_RARE = new HashSet<String>(
      Arrays.asList("the", "to", "of", "and", "in", "a", "was", "is", "this"));

  /** Frequency of a word from 0 to 15, working around the builder bug
      above. */
  static int freq(Cdict dict, int idx)
  {
    int f = dict.freq(idx);
    if (f == 0 && TOP_WORDS_STORED_AS_RARE.contains(dict.word(idx)))
      return 15;
    return f;
  }
  /** Positions of the letters on the current text layout. */
  Autocorrect.KeyPositions _keys = Autocorrect.KeyPositions.EMPTY;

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
    _callback.set_current_word(word.isEmpty() ? null : word);
    _handler.removeCallbacks(_continue_search);
    _word = word;
    if (!_enabled)
      return;
    clear();
    _search_used = false;
    long start = SystemClock.uptimeMillis();
    if (word.length() >= 2)
      query_suggestions(word);
    long took = SystemClock.uptimeMillis() - start;
    // The word itself isn't logged, only its length.
    if (took > SLOW_QUERY_MS)
      Logs.persist("Slow suggestions: " + took + "ms for a word of "
          + word.length() + " letters");
    _callback.set_suggestions(this);
    if (_search_used && !_search.done())
      _handler.postDelayed(_continue_search, IDLE_DELAY_MS);
  }

  /** Word currently typed, for the search continued in the background. */
  String _word = "";
  /** The search for corrections of the current word. It's given a short
      time while typing and continued when typing pauses. */
  CorrectionSearch _search = null;
  /** Whether [_search] is for the current word. */
  boolean _search_used = false;
  final Handler _handler = new Handler(Looper.getMainLooper());

  /** Continue the search in short slices so that the keyboard stays
      responsive. Update the suggestions when it is finished, if they
      changed. */
  final Runnable _continue_search = new Runnable()
  {
    public void run()
    {
      CorrectionSearch s = _search;
      // The dictionary might have been changed and closed since.
      if (s == null || s.done() || s.dict != _config.current_dictionary)
        return;
      s.run(SystemClock.uptimeMillis() + SLICE_MS);
      if (!s.done())
      {
        _handler.post(this);
        return;
      }
      String[] prev = Arrays.copyOf(suggestions, MAX_COUNT);
      String prev_autocorrect = autocorrect;
      String prev_emoji = emoji_suggestion;
      clear();
      query_suggestions(_word);
      if (!Arrays.equals(prev, suggestions)
          || !eq(prev_autocorrect, autocorrect)
          || !eq(prev_emoji, emoji_suggestion))
        _callback.set_suggestions(Suggestions.this);
    }
  };

  static boolean eq(String a, String b)
  {
    return (a == null) ? b == null : a.equals(b);
  }

  void clear()
  {
    count = 0;
    for (int i = 0; i < MAX_COUNT; i++)
      suggestions[i] = null;
    emoji_suggestion = null;
    autocorrect = null;
  }

  /** Add a suggestion if there's room and it's not already there. */
  void add(String s)
  {
    if (s == null || count >= MAX_COUNT)
      return;
    for (int i = 0; i < count; i++)
      if (suggestions[i].equals(s))
        return;
    suggestions[count++] = s;
  }

  void query_suggestions(String word)
  {
    PersonalDictionary pdict = _config.personal_dictionary;
    Cdict dict = _config.current_dictionary;
    boolean upper = Character.isUpperCase(word.charAt(0));
    // Leave room for the dictionary's suggestions.
    if (pdict != null && !pdict.get_all().isEmpty())
      count = pdict.find_suggestions(word, suggestions, 0, PAGE_SIZE);
    String personal = (pdict == null) ? null : pdict.lookup(word);
    if (personal != null && !personal.equals(word))
      autocorrect = personal;
    if (dict == null)
      return;
    String sword = apply_substitutions(word);
    Cdict.Result r = dict.find(sword);
    if (!r.found)
    {
      Cdict.Result rl = dict.find(sword.toLowerCase());
      if (rl.found)
        r = rl;
    }
    String dict_word = r.found ? dict.word(r.index) : null;
    // A word typed in lowercase that the dictionary only has capitalized is a
    // name ("Nat" for "nat"): more likely a typo than meant.
    boolean name_only = dict_word != null && !upper
      && Character.isUpperCase(dict_word.charAt(0));
    // Words typed in capitals are probably acronyms: leave them alone.
    boolean known = personal != null || (r.found && !name_only)
      || Autocorrect.is_all_caps(word);
    if (dict_word != null)
      add(cap(dict_word, upper));
    if (!known)
    {
      // The best fix goes to the space bar. The best of the other kind (one
      // word or several) is also offered in the suggestions.
      String[] fixes = best_corrections(word, sword, dict);
      if (fixes[0] != null)
      {
        autocorrect = cap(fixes[0], upper);
        add(autocorrect);
      }
      if (fixes[1] != null)
        add(cap(fixes[1], upper));
    }
    else
    {
      // Known words aren't corrected but the words the user's letter mix-ups
      // lead to are offered.
      for (String v : Autocorrect.confusion_variants(sword.toLowerCase(),
            _config.letter_confusions, 2, 64))
      {
        Cdict.Result vr = dict.find(v);
        if (vr.found && !Autocorrect.is_all_caps(dict.word(vr.index)))
          add(cap(dict.word(vr.index), upper));
      }
    }
    int[] suffixes = dict.suffixes(r, MAX_COUNT);
    // Disable distance search for small words
    int[] dist = (word.length() < 3 || count + 1 >= MAX_COUNT) ? NO_RESULTS :
      dict.distance(sword, 1, MAX_COUNT);
    for (int j = 0; j < MAX_COUNT && count < MAX_COUNT; j++)
    {
      if (suffixes.length > j)
        add(cap(dict.word(suffixes[j]), upper));
      if (dist.length > j)
        add(cap(dict.word(dist[j]), upper));
    }
    if (!known && autocorrect == null && _config.space_bar_complete_words)
      for (int s : suffixes)
      {
        String w = cap(dict.word(s), upper);
        if (!w.equalsIgnoreCase(word))
        {
          autocorrect = w;
          break;
        }
      }
    move_to_front(autocorrect);
    emoji_suggestion = query_emoji(sword); // word with substitutions applied
  }

  /** Put the word the space bar will insert first, in the middle of the
      suggestions bar. */
  void move_to_front(String w)
  {
    if (w == null)
      return;
    int i = 0;
    while (i < count && !suggestions[i].equals(w))
      i++;
    if (i == count)
    {
      if (count < MAX_COUNT)
        count++;
      i = count - 1;
    }
    for (; i > 0; i--)
      suggestions[i] = suggestions[i - 1];
    suggestions[0] = w;
  }

  /** Corrections for an unknown word that don't change too much of it:
      [0] is the best one, [1] the best one of the other kind (a single word
      if [0] is a split, or the reverse). Either can be [null]. Single words
      come from changing a letter (preferably to a key next to it or to a
      letter the user often mixes up), adding or removing one, or swapping
      two. Splits are for when the space bar was missed. Corrections are
      ranked by how much they change and how common the words are. */
  String[] best_corrections(String word, String sword, Cdict dict)
  {
    Autocorrect.Confusions conf = _config.letter_confusions;
    int max_change = _config.autocorrect_max_change;
    int len = word.length();
    String lword = sword.toLowerCase();
    if (_search == null || !_search.is_for(lword, dict, conf, _keys))
    {
      _search = new CorrectionSearch(lword, dict, conf, _keys);
      // Finds candidates for letters not on the layout.
      if (len >= 3 && len <= MAX_EDITED_LENGTH)
        for (int idx : dict.distance(sword, 1, CORRECTION_CANDIDATES))
          _search.candidates.add(idx);
      for (String v : Autocorrect.confusion_variants(lword, conf, 2, 64))
      {
        Cdict.Result vr = dict.find(v);
        if (vr.found)
          _search.candidates.add(vr.index);
      }
    }
    _search.run(SystemClock.uptimeMillis() + TYPING_BUDGET_MS);
    _search_used = true;
    Set<Integer> candidates = _search.candidates;
    String best_word = null;
    float best_word_rank = Float.MAX_VALUE;
    for (int idx : candidates)
    {
      String w = dict.word(idx);
      // Acronyms like "IMA" would replace ordinary words.
      if (Autocorrect.is_all_caps(w))
        continue;
      float c = Autocorrect.cost(word, w, conf, _keys);
      if (!Autocorrect.within_limit(c, len, max_change))
        continue;
      float rank = Autocorrect.rank(c, freq(dict, idx));
      if (rank < best_word_rank)
      {
        best_word = w;
        best_word_rank = rank;
      }
    }
    PersonalDictionary pdict = _config.personal_dictionary;
    if (pdict != null)
      for (PersonalDictionary.Entry e : pdict.get_all())
      {
        float c = Autocorrect.cost(word, e.word, conf, _keys);
        if (!Autocorrect.within_limit(c, len, max_change))
          continue;
        float rank = Autocorrect.rank(c, 15);
        if (rank < best_word_rank)
        {
          best_word = e.replacement;
          best_word_rank = rank;
        }
      }
    String best_split = null;
    float best_split_rank = Float.MAX_VALUE;
    if (_config.autocorrect_split_words && len >= 3)
    {
      Autocorrect.Split sp = _search.split(new DictLookup(dict));
      // Not limited by [max_change]: splitting doesn't change any letter.
      if (sp != null)
      {
        best_split = sp.text;
        best_split_rank = Autocorrect.rank(sp.cost(), sp.min_freq);
      }
    }
    if (best_split_rank < best_word_rank)
      return new String[]{ best_split, best_word };
    return new String[]{ best_word, best_split };
  }

  /** Letters that can be typed by mistake: the ones on the layout. */
  static String alphabet(Autocorrect.KeyPositions keys)
  {
    String l = keys.letters();
    return (l.length() < 10 ? DEFAULT_ALPHABET : l) + "'";
  }

  /** Looks up the words one edit away from a typed word, most likely
      mistakes first, until a deadline. Can be continued later. */
  static final class CorrectionSearch
  {
    final String word;
    final Cdict dict;
    final Autocorrect.Confusions conf;
    final Autocorrect.KeyPositions keys;
    /** Dictionary index of the words found so far. */
    final Set<Integer> candidates = new HashSet<Integer>();
    List<String> _edits = null;
    int _next = 0;
    boolean _split_done = false;
    Autocorrect.Split _split = null;

    CorrectionSearch(String w, Cdict d, Autocorrect.Confusions c,
        Autocorrect.KeyPositions k)
    {
      word = w;
      dict = d;
      conf = c;
      keys = k;
      if (w.length() < 3 || w.length() > MAX_EDITED_LENGTH)
        _edits = new ArrayList<String>();
    }

    boolean is_for(String w, Cdict d, Autocorrect.Confusions c,
        Autocorrect.KeyPositions k)
    {
      return word.equals(w) && dict == d && conf == c && keys == k;
    }

    boolean done()
    {
      return _edits != null && _next >= _edits.size();
    }

    void run(long deadline)
    {
      if (_edits == null)
        _edits = Autocorrect.edits(word, alphabet(keys), conf, keys);
      while (_next < _edits.size())
      {
        Cdict.Result r = dict.find(_edits.get(_next++));
        if (r.found)
          candidates.add(r.index);
        if ((_next & 15) == 0 && SystemClock.uptimeMillis() > deadline)
          return;
      }
    }

    /** Splitting into several words is cheap enough compared to the edits
        to be done at once. Done once per word. */
    Autocorrect.Split split(Autocorrect.Lookup lookup)
    {
      if (!_split_done)
      {
        _split = Autocorrect.split(word, lookup, 3);
        _split_done = true;
      }
      return _split;
    }
  }

  /** Remember where the letters are on the text layout. */
  public void set_layout(KeyboardData kb)
  {
    if (kb == null)
      return;
    Autocorrect.KeyPositions kp = new Autocorrect.KeyPositions();
    float y = 0.f;
    for (KeyboardData.Row row : kb.rows)
    {
      y += row.shift;
      float x = 0.f;
      for (KeyboardData.Key k : row.keys)
      {
        x += k.shift;
        KeyValue v = k.keys[0];
        if (v != null && v.getKind() == KeyValue.Kind.Char
            && Character.isLetter(v.getChar()))
          kp.add(v.getChar(), x + k.width / 2.f, y + row.height / 2.f);
        x += k.width;
      }
      y += row.height;
    }
    _keys = kp;
  }

  final class DictLookup implements Autocorrect.Lookup
  {
    final Cdict _dict;
    DictLookup(Cdict d) { _dict = d; }

    /** The dictionary entry for [w], also trying it capitalized ("I"). */
    Cdict.Result find(String w)
    {
      Cdict.Result r = _dict.find(w);
      Cdict.Result rc = _dict.find(cap(w, true));
      if (!r.found || (rc.found && freq(_dict, rc.index) > freq(_dict, r.index)))
        return rc;
      return r;
    }

    public int score(String w)
    {
      PersonalDictionary pdict = _config.personal_dictionary;
      if (pdict != null && pdict.lookup(w) != null)
        return 15;
      Cdict.Result r = find(w);
      if (!r.found || Autocorrect.is_all_caps(_dict.word(r.index)))
        return -1;
      return freq(_dict, r.index);
    }

    public String form(String w)
    {
      PersonalDictionary pdict = _config.personal_dictionary;
      String p = (pdict == null) ? null : pdict.lookup(w);
      if (p != null)
        return p;
      Cdict.Result r = find(w);
      return r.found ? _dict.word(r.index) : w;
    }
  }

  static String cap(String s, boolean upper)
  {
    if (!upper || s.isEmpty())
      return s;
    return s.substring(0, 1).toUpperCase() + s.substring(1);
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
    /** Called with the word currently being typed, or [null] when no word. */
    public void set_current_word(String word);
  }
}
