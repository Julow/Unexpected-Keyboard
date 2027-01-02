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

/** Read-only German bigram/trigram model. See scripts/train_de_context.py. */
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
    boolean exact = count > 0 && word.equalsIgnoreCase(slots[0]);
    int space = context.indexOf(' ');
    String previous = context.substring(space + 1);
    // A recognized singular may still lack its plural in the word list.
    boolean split = word.length() >= MIN_COMPOUND && word.length() <= 64;
    if (!split && !_next.containsKey(context) && !_next.containsKey(previous))
      return count;
    LinkedHashSet<String> ranked = new LinkedHashSet<>();
    if (exact)
      ranked.add(slots[0]);
    int max_predictions = word.isEmpty() ? limit : limit - 1;
    predict(ranked, context, word, max_predictions);
    if (space >= 0 && ranked.size() < max_predictions)
      predict(ranked, previous, word, max_predictions);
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

  private void predict(LinkedHashSet<String> ranked, String context, String prefix, int limit)
  {
    String[] words = _next.get(context);
    if (words == null)
      return;
    boolean upper = !prefix.isEmpty() && Character.isUpperCase(prefix.codePointAt(0));
    for (String word : words)
    {
      if (ranked.size() >= limit)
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
