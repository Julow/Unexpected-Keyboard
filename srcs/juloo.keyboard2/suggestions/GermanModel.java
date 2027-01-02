package juloo.keyboard2.suggestions;

import android.content.res.Resources;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import juloo.cdict.Cdict;
import juloo.keyboard2.Logs;
import juloo.keyboard2.R;
import juloo.keyboard2.Utils;

/** Read-only German word and context model. See scripts/train_de_context.py. */
public final class GermanModel
{
  private final HashMap<String, String[]> _next = new HashMap<>();

  public static GermanModel load(Resources res)
  {
    try (BufferedReader input = new BufferedReader(new InputStreamReader(
            res.openRawResource(R.raw.de_context), StandardCharsets.UTF_8)))
    {
      return new GermanModel(input);
    }
    catch (IOException e)
    {
      Logs.exn("Cannot load German context suggestions", e);
      return null;
    }
  }

  GermanModel(BufferedReader input) throws IOException
  {
    String line;
    while ((line = input.readLine()) != null)
    {
      int tab = line.indexOf('\t');
      if (tab <= 0 || tab == line.length() - 1)
        throw new IOException("Invalid German context model");
      _next.put(line.substring(0, tab), line.substring(tab + 1).split(" "));
    }
  }

  /** Keep exact matches first. Fall back to the preceding word and the
      dictionary. Only keep spelling corrections if nothing fits the prefix. */
  int complete(String context, String word, Cdict dict, String[] slots, int count, int limit)
  {
    return complete(context, word, dict, slots, count, limit, null);
  }

  int complete(String context, String word, Cdict dict, String[] slots, int count,
      int limit, PersonalDictionary personal)
  {
    boolean exact = count > 0 && word.equalsIgnoreCase(slots[0]);
    int space = context.indexOf(' ');
    String previous = context.substring(space + 1);
    // A recognized singular may still lack its plural in the word list.
    boolean split = word.length() >= MIN_COMPOUND && word.length() <= 64;
    String fallback = lowercase_completion(word, slots, count);
    if (personal == null && !split && fallback == null
        && !_next.containsKey(context) && !_next.containsKey(previous))
      return count;
    LinkedHashSet<String> ranked = new LinkedHashSet<>();
    if (exact)
      ranked.add(slots[0]);
    else if (word.equals(fallback))
      ranked.add(word);
    int max_predictions = word.isEmpty() ? limit : limit - 1;
    if (personal != null)
    {
      if (space >= 0)
        predict(ranked, personal.matches(context, word, max_predictions), word, max_predictions);
      if (!previous.isEmpty() && ranked.size() < max_predictions)
        predict(ranked, personal.matches(previous, word, max_predictions), word, max_predictions);
      if (word.length() >= 2 && ranked.size() < max_predictions)
        predict(ranked, personal.matches("", word, max_predictions), word, max_predictions);
    }
    predict(ranked, _next.get(context), word, max_predictions);
    if (space >= 0 && ranked.size() < max_predictions)
      predict(ranked, _next.get(previous), word, max_predictions);
    if (fallback != null && ranked.size() < max_predictions)
      ranked.add(fallback);
    // Keep literal completions ahead of speculative compound splits.
    for (int i = 0; i < count && ranked.size() < limit; i++)
      if (slots[i].regionMatches(true, 0, word, 0, word.length()))
        ranked.add(slots[i]);
    if (split && ranked.size() < limit)
      compounds(ranked, word, dict, limit);
    if (ranked.isEmpty())
      return count;
    Arrays.fill(slots, null);
    ranked.toArray(slots);
    return ranked.size();
  }

  /** Fill a missing lowercase spelling or bring a common word into the
      first three choices. Each prefix bucket contains at most 16 words. */
  private String lowercase_completion(String prefix, String[] slots, int count)
  {
    if (prefix.length() < 3 || prefix.length() > 32 || !Character.isLowerCase(prefix.codePointAt(0)))
      return null;
    String[] words = _next.get("#" + prefix.substring(0, 3));
    if (words == null)
      return null;
    for (String word : words)
      if (word.startsWith(prefix))
      {
        for (int i = 0; i < Math.min(count, 3); i++)
          if (word.equals(slots[i]) || (count < 3 && slots[i].startsWith(prefix)
                && slots[i].length() > prefix.length()))
            return null;
        return word;
      }
    return null;
  }

  private void predict(LinkedHashSet<String> ranked, String[] words, String prefix, int limit)
  {
    if (words == null)
      return;
    boolean upper = !prefix.isEmpty() && Character.isUpperCase(prefix.codePointAt(0));
    for (String word : words)
    {
      if (word == null || ranked.size() >= limit)
        break;
      if (word.regionMatches(true, 0, prefix, 0, prefix.length()))
        ranked.add(upper ? Utils.capitalize_string(word) : word);
    }
  }

  // Try the longest first noun first. Bound prefix lookups on long input.
  private static final int MIN_NOUN = 4;
  private static final int MIN_TAIL = 3;
  private static final int MIN_COMPOUND = MIN_NOUN + MIN_TAIL;
  private static final int MAX_TAIL = 12;

  private static void compounds(LinkedHashSet<String> ranked, String word, Cdict dict, int limit)
  {
    String lower = word.toLowerCase(Locale.GERMAN);
    String noun = Utils.capitalize_string(lower);
    if (noun.length() != lower.length())
      return;
    int start = Math.max(MIN_NOUN, lower.length() - MAX_TAIL);
    for (int cut = lower.length() - MIN_TAIL; cut >= start; cut--)
    {
      String head = noun.substring(0, cut);
      // A typed linking s is part of the compound, never add one implicitly.
      if (!dict.find(head).found && !(cut > MIN_NOUN && head.endsWith("s")
            && dict.find(head.substring(0, cut - 1)).found))
        continue;
      String tail = Utils.capitalize_string(lower.substring(cut));
      Cdict.Result r = dict.find(tail);
      int before = ranked.size();
      if (r.found)
        ranked.add(noun);
      if (ranked.size() == limit)
        return;
      for (int index : dict.suffixes(r, limit))
      {
        String suffix = dict.word(index);
        if (suffix.startsWith(tail))
          ranked.add(noun + suffix.substring(tail.length()));
        if (ranked.size() == limit)
          return;
      }
      if (ranked.size() > before)
        return;
    }
  }
}
