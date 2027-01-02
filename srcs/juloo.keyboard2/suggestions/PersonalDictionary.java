package juloo.keyboard2.suggestions;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.SharedPreferences;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import juloo.cdict.Cdict;
import juloo.keyboard2.Config;
import juloo.keyboard2.DirectBootAwarePreferences;
import juloo.keyboard2.EditorConfig;
import juloo.keyboard2.KeyEventHandler;
import juloo.keyboard2.Utils;
import juloo.keyboard2.prefs.LearningAppsPreference;

/** UI thread only. Persist repeated words and transitions, never editor text,
    timestamps, application names or a log of input events. */
public final class PersonalDictionary
{
  private static final String STORE = "personal_vocabulary";
  public static final int CAPACITY = 2048;
  private static final int MAX_WORD_LENGTH = 32;
  public static final int MAX_KEY_LENGTH = 3 * MAX_WORD_LENGTH + 2;
  private static final int MAX_COUNT = 255;
  private static final int MAX_PENDING = 512;
  private static PersonalDictionary _instance;
  private final SharedPreferences _prefs;
  private final TreeMap<String, Integer> _counts = new TreeMap<>();
  // Number of learned entries ending in each word, including phrases only.
  private final TreeMap<String, Integer> _targets = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
  private final LinkedHashSet<String> _pending = new LinkedHashSet<>();

  // Hold a checked word across closing punctuation until a real separator.
  private String _terminated;
  private int _letters;
  private boolean _after_prompt;
  private String _previous = "";
  private String _pair = "";

  public static PersonalDictionary for_editor(Context ctx, Config conf)
  {
    if (!conf.editor_config.allows_learning(conf)
        || LearningAppsPreference.excluded(ctx, conf.editor_config.packageName))
      return null;
    return open(ctx);
  }

  private static PersonalDictionary open(Context ctx)
  {
    KeyguardManager lock = (KeyguardManager)ctx.getSystemService(Context.KEYGUARD_SERVICE);
    if (lock == null || lock.isKeyguardLocked())
      return null;
    SharedPreferences prefs = DirectBootAwarePreferences.unlocked(ctx, STORE);
    if (prefs == null)
      return null;
    if (_instance == null || _instance._prefs != prefs)
      _instance = new PersonalDictionary(prefs);
    return _instance;
  }

  PersonalDictionary(SharedPreferences prefs)
  {
    _prefs = prefs;
    for (Map.Entry<String, ?> entry : prefs.getAll().entrySet())
      if (entry.getValue() instanceof Integer && (Integer)entry.getValue() >= 2)
        put(entry.getKey(), (Integer)entry.getValue());
  }

  /** Copy only confirmed counts. Pending words and editor state stay here. */
  public static Map<String, Integer> snapshot(Context ctx)
  {
    PersonalDictionary d = open(ctx);
    return d == null ? null : new TreeMap<>(d._counts);
  }

  /** Keys are ":Word", "history:Word" or "older history:Word". */
  public static boolean valid_entries(Map<String, Integer> entries)
  {
    if (entries == null || entries.size() > CAPACITY)
      return false;
    for (Map.Entry<String, Integer> e : entries.entrySet())
    {
      String key = e.getKey();
      Integer count = e.getValue();
      if (count == null || count < 2 || count > MAX_COUNT || key == null
          || key.length() > MAX_KEY_LENGTH || EditorConfig.sensitive_hint(key))
        return false;
      int colon = key.indexOf(':');
      if (colon < 0 || !ordinary_word(target(key)))
        return false;
      if (colon == 0)
        continue;
      String[] history = key.substring(0, colon).split(" ", -1);
      if (history.length > 2)
        return false;
      for (String word : history)
        if (!word.equals(word.toLowerCase(Locale.GERMAN)) || !ordinary_word(word, true))
          return false;
    }
    return true;
  }

  /** Keep the larger count so repeated imports never inflate frequencies.
      Reject the entire import if any local entry would have to be evicted. */
  static Map<String, Integer> import_changes(Map<String, Integer> local,
      Map<String, Integer> entries)
  {
    if (!valid_entries(entries))
      return null;
    int size = local.size();
    Map<String, Integer> changes = new TreeMap<>();
    for (Map.Entry<String, Integer> e : entries.entrySet())
    {
      Integer prior = local.get(e.getKey());
      if (prior != null && prior >= e.getValue())
        continue;
      if (prior == null)
        size++;
      if (size > CAPACITY)
        return null;
      changes.put(e.getKey(), e.getValue());
    }
    return changes;
  }

  public static boolean can_merge(Context ctx, Map<String, Integer> entries)
  {
    PersonalDictionary d = open(ctx);
    return d != null && import_changes(d._counts, entries) != null;
  }

  public static boolean merge(Context ctx, Map<String, Integer> entries)
  {
    PersonalDictionary d = open(ctx);
    if (d == null)
      return false;
    Map<String, Integer> changes = import_changes(d._counts, entries);
    if (changes == null)
      return false;
    if (!changes.isEmpty())
    {
      d._pending.removeAll(changes.keySet());
      d.write_counts(changes, false);
    }
    return true;
  }

  /** Restore the entire confirmed vocabulary, including lower counts or an empty backup. */
  public static boolean replace(Context ctx, Map<String, Integer> entries)
  {
    PersonalDictionary d = open(ctx);
    if (d == null || !valid_entries(entries))
      return false;
    d._pending.clear();
    d.write_counts(entries, true);
    return true;
  }

  public static boolean clear(Context ctx)
  {
    return replace(ctx, Collections.emptyMap());
  }

  private void edited(SharedPreferences.Editor edit)
  {
    interrupt();
    edit.apply();
    refresh_suggestions();
  }

  private static void refresh_suggestions()
  {
    Config conf = Config.globalConfig();
    if (conf != null && conf.handler != null)
      conf.handler.dictionary_changed();
  }

  void reset()
  {
    interrupt();
    _letters = 0;
    _after_prompt = false;
  }

  /** After an edit, ignore even a plausible suffix until the next space. */
  void interrupt()
  {
    _letters = -1;
    _terminated = null;
    _previous = _pair = "";
  }

  public static boolean separator(String text)
  {
    return text.equals(" ") || text.equals("\n") || text.equals("\t");
  }

  /** Closing punctuation alone cannot distinguish "Haus!" from "Haus!7".
      Wait for whitespace before accepting a complete token. */
  public void typed(String text, String completed, Cdict dict, boolean remote)
  {
    if (EditorConfig.sensitive_hint(completed))
    {
      interrupt();
      _after_prompt = true;
      return;
    }
    boolean separator = separator(text);
    boolean quote = text.length() == 1 && "\"'„“”‚‘’›‹»«".indexOf(text.charAt(0)) >= 0;
    if (_letters == 0 && text.length() == 1
        && (quote || Character.getType(text.charAt(0)) == Character.START_PUNCTUATION))
    {
      _previous = _pair = "";
      return;
    }
    if (!separator && !(quote || KeyEventHandler.closes_word(text)))
    {
      if (_terminated == null && _letters >= 0 && _letters < MAX_WORD_LENGTH && text.length() == 1
          && (Character.isLetter(text.charAt(0)) || text.equals("-")))
        _letters++;
      else
        interrupt();
      return;
    }
    boolean end = _terminated != null;
    if (end)
    {
      if (!separator)
        return;
      completed = _terminated;
      _terminated = null;
    }
    else if (!separator)
    {
      if (_letters >= 2 && completed != null && completed.length() == _letters
          && ordinary_word(completed))
        _terminated = completed;
      else
        interrupt();
      return;
    }
    if (_after_prompt && (completed == null || completed.isEmpty()))
      return;
    if (_after_prompt || _letters < 2 || completed == null || completed.length() != _letters
        || !ordinary_word(completed) || dict == null)
    {
      reset();
      return;
    }
    String lower = completed.toLowerCase(Locale.GERMAN);
    // A correction, prefix or unaccented alias is not spelling evidence.
    // Explicitly added personal words are never a remote learning source.
    if ((remote || !_counts.containsKey(":" + completed)) && !known_word(dict, completed))
    {
      reset();
      return;
    }
    _letters = 0;
    SharedPreferences.Editor edit = _prefs.edit();
    boolean added = !remote && count(edit, ":" + completed);
    if (!_previous.isEmpty())
      added |= count(edit, _previous + ":" + completed);
    if (!_pair.isEmpty())
      added |= count(edit, _pair + ":" + completed);
    edit.apply();
    if (end || !text.equals(" "))
      reset();
    else
    {
      _pair = _previous.isEmpty() ? "" : _previous + " " + lower;
      _previous = lower;
    }
    // The space was drawn before its completed word was learned.
    if (added)
      refresh_suggestions();
  }

  private static boolean known_word(Cdict dict, String word)
  {
    String lower = word.toLowerCase(Locale.GERMAN);
    if (matches_dictionary(dict, lower, word)
        || matches_dictionary(dict, Utils.capitalize_string(lower), word)
        || (!word.equals(lower) && matches_dictionary(dict, word, word)))
      return true;
    if (word.indexOf('-') < 0)
      return false;
    for (String part : word.split("-", -1))
      if (part.length() < 2 || !known_word(dict, part))
        return false;
    return true;
  }

  private static boolean matches_dictionary(Cdict dict, String key, String word)
  {
    Cdict.Result r = dict.find(key);
    if (r.found)
      for (int i = 0; i < Math.max(1, r.range); i++)
        if (dict.word(r.index + i).equalsIgnoreCase(word))
          return true;
    return false;
  }

  boolean contains(String word)
  {
    return _targets.containsKey(word);
  }

  private void write_counts(Map<String, Integer> entries, boolean replace)
  {
    SharedPreferences.Editor edit = _prefs.edit();
    if (replace)
    {
      edit.clear();
      _counts.clear();
      _targets.clear();
    }
    for (Map.Entry<String, Integer> e : entries.entrySet())
      store(edit, e.getKey(), e.getValue());
    edited(edit);
  }

  private static String target(String key)
  {
    return key.substring(key.indexOf(':') + 1);
  }

  private void put(String key, int count)
  {
    if (_counts.put(key, count) == null)
    {
      String word = target(key);
      Integer entries = _targets.get(word);
      _targets.put(word, entries == null ? 1 : entries + 1);
    }
  }

  /** null original adds a word, null replacement forgets it. */
  public static boolean change(Context ctx, String original, String replacement)
  {
    if (replacement != null && (!ordinary_word(replacement) || EditorConfig.sensitive_hint(replacement)))
      return false;
    PersonalDictionary d = open(ctx);
    if (d == null || (original == null && replacement == null)
        || (original != null && !d.contains(original)))
      return false;
    if (original == null)
    {
      SharedPreferences.Editor edit = d._prefs.edit();
      String key = ":" + replacement;
      d._pending.remove(key);
      if (!d._counts.containsKey(key))
        d.store(edit, key, 2);
      d.edited(edit);
    }
    else
    {
      // Rebuild once so merging two spellings never loses an existing count.
      TreeMap<String, Integer> revised = new TreeMap<>();
      for (Map.Entry<String, Integer> e : d._counts.entrySet())
      {
        String key = revise(e.getKey(), original, replacement);
        if (key != null)
        {
          Integer prior = revised.get(key);
          revised.put(key, Math.min(MAX_COUNT, e.getValue() + (prior == null ? 0 : prior)));
        }
      }
      Iterator<String> pending = d._pending.iterator();
      while (pending.hasNext())
        if (revise(pending.next(), original, null) == null)
          pending.remove();
      d.write_counts(revised, true);
    }
    return true;
  }

  /** Match complete tokens in both history positions and in the result. */
  static String revise(String key, String original, String replacement)
  {
    String[] words = key.split("[ :]", -1);
    int last = words.length - 1;
    for (int i = 0; i <= last; i++)
      if (words[i].equalsIgnoreCase(original))
      {
        if (replacement == null)
          return null;
        words[i] = i == last ? replacement : replacement.toLowerCase(Locale.GERMAN);
      }
    return words[0] + (last == 2 ? " " + words[1] : "") + ":" + words[last];
  }

  static boolean ordinary_word(String word)
  {
    return ordinary_word(word, false);
  }

  private static boolean ordinary_word(String word, boolean history)
  {
    if (word.length() < 2 || word.length() > MAX_WORD_LENGTH)
      return false;
    if (word.indexOf('-') >= 0)
    {
      for (String part : word.split("-", -1))
        if (!ordinary_word(part) && !part.matches(history ? "[a-zäöü]{1,5}" : "[A-ZÄÖÜ]{1,5}"))
          return false;
      return true;
    }
    int vowels = 0;
    for (int i = 0; i < word.length(); i++)
    {
      char c = word.charAt(i);
      if (!Character.isLetter(c) || (i > 0 && !Character.isLowerCase(c)))
        return false;
      if (i >= 3 && word.charAt(i-3) == c && word.charAt(i-2) == c && word.charAt(i-1) == c)
        return false;
      if ("aeiouyäöü".indexOf(Character.toLowerCase(c)) >= 0)
        vowels++;
    }
    return vowels * 7 >= word.length();
  }

  private boolean count(SharedPreferences.Editor edit, String key)
  {
    Integer n = _counts.get(key);
    if (n == null)
    {
      if (!_pending.remove(key))
      {
        if (_pending.size() >= MAX_PENDING)
          _pending.remove(_pending.iterator().next());
        _pending.add(key);
        return false;
      }
      n = 1;
    }
    if (n < MAX_COUNT)
      store(edit, key, n + 1);
    return n == 1;
  }

  private void store(SharedPreferences.Editor edit, String key, int count)
  {
    if (count == 2 && _counts.size() >= CAPACITY)
    {
      String victim = _counts.firstKey();
      int lowest = _counts.get(victim);
      for (Map.Entry<String, Integer> e : _counts.entrySet())
        if (e.getValue() < lowest)
        {
          victim = e.getKey();
          lowest = e.getValue();
        }
      edit.remove(victim);
      _counts.remove(victim);
      String word = target(victim);
      int entries = _targets.get(word);
      if (entries == 1)
        _targets.remove(word);
      else
        _targets.put(word, entries - 1);
    }
    put(key, count);
    edit.putInt(key, count);
  }

  /** Keep only the best few matching words for the requested history. */
  String[] matches(String history, String prefix, int limit)
  {
    String start = history + ":";
    String[] best = new String[limit];
    int[] scores = new int[limit];
    for (Map.Entry<String, Integer> e : _counts.tailMap(start).entrySet())
    {
      String key = e.getKey();
      if (!key.startsWith(start))
        break;
      if (!key.regionMatches(true, start.length(), prefix, 0, prefix.length()))
        continue;
      int score = e.getValue();
      int i = limit;
      while (i > 0 && scores[i - 1] < score)
      {
        if (i < limit)
        {
          scores[i] = scores[i - 1];
          best[i] = best[i - 1];
        }
        i--;
      }
      if (i < limit)
      {
        scores[i] = score;
        best[i] = target(key);
      }
    }
    return best;
  }
}
