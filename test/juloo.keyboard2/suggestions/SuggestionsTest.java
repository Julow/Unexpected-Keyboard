package juloo.keyboard2.suggestions;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class SuggestionsTest
{
  private final Suggestions results = new Suggestions(null, null);

  @Test public void exact_then_alternating_suffixes_and_corrections()
  {
    List<String> words = Arrays.asList("he", "her", "we", "hero", "the", "hello");
    results.rank(words::get, 0, new int[] {1, 3, 5}, new int[] {2, 4}, false, 6);
    assertEquals(6, results.count);
    assertArrayEquals(words.toArray(), results.suggestions);
  }

  @Test public void skip_aliases_and_duplicates_after_capitalization()
  {
    List<String> words = Arrays.asList("ladegerät", "Ladegerät", "ladegeräte",
        "ladegeräte", "ladegeräten", "lader", "ladung", "laden");
    results.rank(words::get, 0, new int[] {1, 2, 3, 4, 5, 6, 7},
        new int[] {2, 3}, true, 6);
    assertEquals(6, results.count);
    assertArrayEquals(new String[] { "Ladegerät", "Ladegeräte", "Ladegeräten",
        "Lader", "Ladung", "Laden" }, results.suggestions);
  }

  @Test public void respect_limit_and_clear_previous_results()
  {
    List<String> words = Arrays.asList("arm", "Arm", "arm", "arms", "art");
    results.rank(words::get, -1, new int[] {0, 2, 3}, new int[] {1, 4}, false, 3);
    assertEquals(3, results.count);
    assertArrayEquals(new String[] { "arm", "Arm", "art", null, null, null },
        results.suggestions);
    results.emoji_suggestion = "⚡";
    results.rank(words::get, -1, Suggestions.NO_RESULTS, new int[] {4}, false, 3);
    assertEquals(1, results.count);
    assertArrayEquals(new String[] { "art", null, null, null, null, null },
        results.suggestions);
    assertNull(results.emoji_suggestion);
  }
}
