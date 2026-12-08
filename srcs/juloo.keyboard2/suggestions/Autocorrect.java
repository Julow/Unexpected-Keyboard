package juloo.keyboard2.suggestions;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Scoring used to decide whether a typed word should be corrected. Free of
    Android and dictionary dependencies. */
public final class Autocorrect
{
  /** Cost of an ordinary edit (substitution, insertion, deletion, swap). */
  public static final float EDIT_COST = 1.f;
  /** Cost of substituting a letter the user often mistypes for another. */
  public static final float CONFUSED_COST = 0.25f;
  /** Cost of a letter that differs only by its accent, or of a missing
      apostrophe. */
  public static final float ACCENT_COST = 0.25f;
  /** Cost of hitting a key next to the intended one. */
  public static final float ADJACENT_COST = 0.6f;
  /** Cost of swapping two neighbouring letters, a frequent mistake. */
  public static final float SWAP_COST = 0.5f;
  /** Cost of a double letter typed once, or a letter typed twice. */
  public static final float DOUBLE_LETTER_COST = 0.5f;
  /** Added when the first letter is changed, a rarer mistake. */
  public static final float FIRST_LETTER_PENALTY = 0.3f;
  /** Cost of each space inserted when splitting a word. */
  public static final float SPLIT_COST = 1.f;
  /** How much a word's frequency (0 to 15) counts against its edit cost when
      ranking corrections. One frequency step is worth this share of an
      edit. Tuned on simulated typos with the English dictionary. */
  public static final float FREQ_WEIGHT = 0.3f;

  /** Ranking of a correction, lower is better. */
  public static float rank(float cost, int freq)
  {
    return cost - FREQ_WEIGHT * freq;
  }

  /** Whether a word of 2 letters or more is written in capitals only, like
      an acronym. "I" is not. */
  public static boolean is_all_caps(String w)
  {
    int letters = 0;
    for (int i = 0; i < w.length(); i++)
    {
      char c = w.charAt(i);
      if (Character.isLowerCase(c))
        return false;
      if (Character.isLetter(c))
        letters++;
    }
    return letters >= 2;
  }

  /** Minimum frequency (0 to 15) for a word to be used when splitting.
      Short words must be very common, so that rare abbreviations don't cause
      splits, while long words can be rarer. */
  public static int split_min_freq(int length)
  {
    switch (length)
    {
      case 1: return 13;
      case 2: return 12;
      case 3: return 10;
      case 4: return 8;
      case 5: return 6;
      default: return 4;
    }
  }

  /** How good a word is as part of a split, on the same scale as a
      frequency. Long words get credit for being unlikely by chance. */
  static int split_part_score(int length, int freq)
  {
    return Math.min(15, freq + 10 - split_min_freq(length));
  }

  /** Where the letters are on the current layout, to know which keys are
      next to each other. Positions are in key widths. */
  public static final class KeyPositions
  {
    final Map<Character, float[]> _pos = new HashMap<Character, float[]>();
    final StringBuilder _letters = new StringBuilder();

    public static final KeyPositions EMPTY = new KeyPositions();

    public void add(char c, float x, float y)
    {
      c = Character.toLowerCase(c);
      if (_pos.containsKey(c))
        return;
      _pos.put(c, new float[]{ x, y });
      _letters.append(c);
    }

    /** Whether two keys touch, including diagonally. */
    public boolean adjacent(char a, char b)
    {
      float[] p = _pos.get(Character.toLowerCase(a));
      float[] q = _pos.get(Character.toLowerCase(b));
      if (p == null || q == null)
        return false;
      float dx = p[0] - q[0], dy = p[1] - q[1];
      return dx * dx + dy * dy <= 1.3f * 1.3f;
    }

    /** The letters on the layout. */
    public String letters() { return _letters.toString(); }
  }

  /** Letters that the user often types in place of others. */
  public static final class Confusions
  {
    /** Typed letter -> letters it might have meant. */
    final Map<Character, String> _map = new HashMap<Character, String>();

    public static final Confusions EMPTY = new Confusions();

    /** Parse a list such as "a>o, e=i". "a>o" means a typed "a" might stand
        for an "o". "e=i" works both ways. */
    public static Confusions parse(String s)
    {
      Confusions c = new Confusions();
      if (s == null)
        return c;
      for (String tok : s.toLowerCase().split("[\\s,;]+"))
      {
        if (tok.length() == 3 && (tok.charAt(1) == '>' || tok.charAt(1) == '='))
        {
          c.add(tok.charAt(0), tok.charAt(2));
          if (tok.charAt(1) == '=')
            c.add(tok.charAt(2), tok.charAt(0));
        }
        else if (tok.length() == 2)
          c.add(tok.charAt(0), tok.charAt(1));
      }
      return c;
    }

    void add(char typed, char meant)
    {
      if (typed == meant)
        return;
      String prev = _map.get(typed);
      if (prev == null)
        _map.put(typed, String.valueOf(meant));
      else if (prev.indexOf(meant) < 0)
        _map.put(typed, prev + meant);
    }

    public boolean is_empty() { return _map.isEmpty(); }

    public boolean confused(char typed, char meant)
    {
      String m = _map.get(Character.toLowerCase(typed));
      return m != null && m.indexOf(Character.toLowerCase(meant)) >= 0;
    }

    /** Letters a typed letter might stand for, never [null]. */
    public String alternatives(char typed)
    {
      String m = _map.get(Character.toLowerCase(typed));
      return (m == null) ? "" : m;
    }
  }

  /** Weighted Damerau-Levenshtein distance from what was [typed] to a
      [candidate]. Case is ignored. */
  public static float cost(String typed, String candidate, Confusions conf)
  {
    return cost(typed, candidate, conf, null);
  }

  public static float cost(String typed, String candidate, Confusions conf,
      KeyPositions keys)
  {
    String a = typed.toLowerCase();
    String b = candidate.toLowerCase();
    int n = a.length(), m = b.length();
    float[][] d = new float[n + 1][m + 1];
    for (int i = 1; i <= n; i++)
      d[i][0] = d[i - 1][0] + delete_cost(a, i - 1);
    for (int j = 1; j <= m; j++)
      d[0][j] = d[0][j - 1] + insert_cost(b, j - 1);
    for (int i = 1; i <= n; i++)
      for (int j = 1; j <= m; j++)
      {
        char x = a.charAt(i - 1), y = b.charAt(j - 1);
        float v = Math.min(d[i - 1][j] + delete_cost(a, i - 1),
            d[i][j - 1] + insert_cost(b, j - 1));
        float sub = sub_cost(x, y, conf, keys);
        if (i == 1 && j == 1 && sub > 0.f)
          sub += FIRST_LETTER_PENALTY;
        v = Math.min(v, d[i - 1][j - 1] + sub);
        if (i > 1 && j > 1 && x == b.charAt(j - 2) && a.charAt(i - 2) == y)
          v = Math.min(v, d[i - 2][j - 2] + SWAP_COST);
        d[i][j] = v;
      }
    return d[n][m];
  }

  /** Cost of the letter at [j] in the candidate missing from what was
      typed. */
  static float insert_cost(String candidate, int j)
  {
    char c = candidate.charAt(j);
    if (c == '\'' || c == '’')
      return ACCENT_COST;
    if (j > 0 && candidate.charAt(j - 1) == c)
      return DOUBLE_LETTER_COST;
    return EDIT_COST;
  }

  /** Cost of the letter at [i] in what was typed being extra. */
  static float delete_cost(String typed, int i)
  {
    if (i > 0 && typed.charAt(i - 1) == typed.charAt(i))
      return DOUBLE_LETTER_COST;
    return EDIT_COST;
  }

  static float sub_cost(char typed, char meant, Confusions conf,
      KeyPositions keys)
  {
    if (typed == meant)
      return 0.f;
    if (conf != null && conf.confused(typed, meant))
      return CONFUSED_COST;
    if (base_char(typed) == base_char(meant))
      return ACCENT_COST;
    if (keys != null && keys.adjacent(typed, meant))
      return ADJACENT_COST;
    return EDIT_COST;
  }

  /** The letter without its accent. */
  static char base_char(char c)
  {
    if (c < 0x80)
      return c;
    String n = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
    return n.isEmpty() ? c : n.charAt(0);
  }

  /** Whether a correction of the given cost changes few enough of a word of
      length [typed_len]. [max_change_percent] is the share of the word that
      can be changed. */
  public static boolean within_limit(float cost, int typed_len,
      int max_change_percent)
  {
    return cost <= typed_len * max_change_percent / 100.f + 0.001f;
  }

  /** Words obtained by replacing up to [max_subs] letters of [word] with the
      letters they might stand for. [word] itself is not included. */
  public static List<String> confusion_variants(String word, Confusions conf,
      int max_subs, int max_count)
  {
    List<String> out = new ArrayList<String>();
    if (conf == null || conf.is_empty())
      return out;
    variants(new StringBuilder(word.toLowerCase()), 0, max_subs, conf, out,
        max_count);
    return out;
  }

  static void variants(StringBuilder w, int from, int subs_left,
      Confusions conf, List<String> out, int max_count)
  {
    if (subs_left == 0)
      return;
    for (int i = from; i < w.length(); i++)
    {
      char orig = w.charAt(i);
      String alts = conf.alternatives(orig);
      for (int k = 0; k < alts.length(); k++)
      {
        if (out.size() >= max_count)
          return;
        w.setCharAt(i, alts.charAt(k));
        out.add(w.toString());
        variants(w, i + 1, subs_left - 1, conf, out, max_count);
        w.setCharAt(i, orig);
      }
    }
  }

  /** Every string one edit away from [word]: a letter removed, added,
      changed or two neighbouring letters swapped. [alphabet] is the letters
      that can be added or changed to. */
  public static List<String> edits(String word, String alphabet)
  {
    return edits(word, alphabet, null, null);
  }

  /** Same as above with the most likely mistakes first: a letter typed
      twice or missing, two letters swapped, a key next to the intended one
      or a letter the user often mixes up. The search for corrections can
      then stop early and still find the common ones. */
  public static List<String> edits(String word, String alphabet,
      Confusions conf, KeyPositions keys)
  {
    List<String> likely = new ArrayList<String>();
    List<String> rest = new ArrayList<String>();
    int n = word.length();
    for (int i = 0; i <= n; i++)
    {
      String pre = word.substring(0, i);
      if (i < n)
        likely.add(pre + word.substring(i + 1));
      if (i < n - 1 && word.charAt(i) != word.charAt(i + 1))
        likely.add(pre + word.charAt(i + 1) + word.charAt(i) + word.substring(i + 2));
      for (int k = 0; k < alphabet.length(); k++)
      {
        char c = alphabet.charAt(k);
        if (i < n && c != word.charAt(i))
        {
          String e = pre + c + word.substring(i + 1);
          if (sub_cost(word.charAt(i), c, conf, keys) < EDIT_COST)
            likely.add(e);
          else
            rest.add(e);
        }
        String e = pre + c + word.substring(i);
        if ((i > 0 && word.charAt(i - 1) == c) || (i < n && word.charAt(i) == c))
          likely.add(e);
        else
          rest.add(e);
      }
    }
    likely.addAll(rest);
    return likely;
  }

  public static interface Lookup
  {
    /** Frequency of the word from 0 to 15, or [-1] if it's not a word. */
    public int score(String word);
    /** How the word is spelled in the dictionary, for example "I" for "i". */
    public String form(String word);
  }

  public static final class Split
  {
    /** The words separated by spaces. */
    public final String text;
    /** Score of the weakest word, used like a frequency for ranking. See
        [split_part_score]. */
    public final int min_freq;
    public final int words;
    Split(String t, int f, int w) { text = t; min_freq = f; words = w; }

    public float cost() { return (words - 1) * SPLIT_COST; }
  }

  /** Split a word that is really several common words stuck together, for
      when the space bar is missed. Uses as few words as possible, at most
      [max_parts], prefering splits whose weakest word is the strongest.
      Returns [null] if the word can't be split. */
  public static Split split(String word, Lookup lookup, int max_parts)
  {
    int n = word.length();
    if (n < 2)
      return null;
    // [parts[i]], [minf[i]]: best split of the first [i] chars.
    int[] parts = new int[n + 1];
    int[] minf = new int[n + 1];
    int[] prev = new int[n + 1];
    minf[0] = Integer.MAX_VALUE;
    for (int i = 1; i <= n; i++)
      parts[i] = -1;
    for (int i = 1; i <= n; i++)
      for (int j = 0; j < i; j++)
      {
        if (parts[j] < 0 || parts[j] + 1 > max_parts)
          continue;
        String p = word.substring(j, i);
        int s = lookup.score(p);
        if (s < split_min_freq(p.length()))
          continue;
        int np = parts[j] + 1;
        int nf = Math.min(minf[j], split_part_score(p.length(), s));
        if (parts[i] < 0 || np < parts[i] || (np == parts[i] && nf > minf[i]))
        {
          parts[i] = np;
          minf[i] = nf;
          prev[i] = j;
        }
      }
    if (parts[n] < 2)
      return null;
    StringBuilder b = new StringBuilder();
    for (int i = n; i > 0; i = prev[i])
    {
      if (b.length() > 0)
        b.insert(0, ' ');
      b.insert(0, lookup.form(word.substring(prev[i], i)));
    }
    return new Split(b.toString(), minf[n], parts[n]);
  }

}
