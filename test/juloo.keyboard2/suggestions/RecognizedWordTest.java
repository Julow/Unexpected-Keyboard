package juloo.keyboard2.suggestions;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class RecognizedWordTest
{
  private final Suggestions results = new Suggestions(null, null);

  @Test public void lowercase_word_skips_capitalized_completions_after_cursor_move()
  {
    List<String> words = Arrays.asList("diese", "dieser", "diesem", "ist", "Istanbul", "Isthmus");
    results.rank(words::get, 0, new int[] {1, 2}, Suggestions.NO_RESULTS, false);
    assertEquals(3, results.count);
    results.rank(words::get, 3, new int[] {4, 5}, Suggestions.NO_RESULTS, false);
    assertEquals(1, results.count);
    assertArrayEquals(new String[] { "ist", null, null }, results.suggestions);
  }

  @Test public void keep_nouns_umlauts_and_distinct_completions()
  {
    List<String> words = Arrays.asList("Haus", "Hause", "Hause", "Häuser");
    results.rank(words::get, 0, new int[] {1, 2, 3}, Suggestions.NO_RESULTS, false);
    assertArrayEquals(new String[] { "Haus", "Hause", "Häuser" }, results.suggestions);
  }

  @Test public void capitalize_before_removing_duplicate_corrections()
  {
    List<String> words = Arrays.asList("tastatur", "Tastatur", "Tastaturen", "Tastaturlayout");
    results.rank(words::get, -1, new int[] {0, 2}, new int[] {1, 3}, true);
    assertArrayEquals(new String[] { "Tastatur", "Tastaturen", "Tastaturlayout" },
        results.suggestions);
  }
}
