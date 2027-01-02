package juloo.keyboard2.suggestions;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class SuggestionsTest
{
  private final Suggestions results = new Suggestions(null, null);

  @Test public void exact_then_suffixes()
  {
    List<String> words = Arrays.asList("he", "her", "here", "hero", "heroes", "hello");
    results.rank(words::get, 0, new int[] {1, 2, 3, 4, 5}, 0, false, 6);
    assertEquals(6, results.count);
    assertArrayEquals(words.toArray(), results.suggestions);
  }

  @Test public void compound_keeps_the_typed_prefix_and_ranked_endings()
  {
    List<String> words = Arrays.asList("haus", "Haus", "Hause", "Häuser");
    results.rank(words::get, 0, new int[] {1, 2, 3}, 0, true, 6);
    results.emoji_suggestion = "🏠";
    results.restore_prefix("E-Auto-");
    assertArrayEquals(new String[] { "E-Auto-Haus", "E-Auto-Hause", "E-Auto-Häuser",
        null, null, null }, results.suggestions);
    assertNull(results.emoji_suggestion);
  }

  @Test public void skip_aliases_and_duplicates_after_capitalization()
  {
    List<String> words = Arrays.asList("ladegerät", "Ladegerät", "ladegeräte",
        "ladegeräte", "ladegeräten", "lader", "ladung", "laden");
    results.rank(words::get, 0, new int[] {1, 2, 3, 4, 5, 6, 7},
        0, true, 6);
    assertEquals(6, results.count);
    assertArrayEquals(new String[] { "Ladegerät", "Ladegeräte", "Ladegeräten",
        "Lader", "Ladung", "Laden" }, results.suggestions);
  }

  @Test public void respect_limit_and_clear_previous_results()
  {
    List<String> words = Arrays.asList("arm", "Arm", "arm", "arms", "art");
    results.rank(words::get, -1, new int[] {0, 2, 3}, 0, false, 3);
    results.add_matches(words::get, new int[] {1, 4}, 2, false, 3);
    assertEquals(3, results.count);
    assertArrayEquals(new String[] { "arm", "arms", "Arm", null, null, null },
        results.suggestions);
    results.emoji_suggestion = "⚡";
    results.rank(words::get, -1, new int[0], 0, false, 3);
    results.add_matches(words::get, new int[] {4}, 1, false, 3);
    assertEquals(1, results.count);
    assertArrayEquals(new String[] { "art", null, null, null, null, null },
        results.suggestions);
    assertNull(results.emoji_suggestion);
  }
}
