package juloo.keyboard2.suggestions;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class RecognizedWordTest
{
  private final Suggestions results = new Suggestions(null, null);

  @Test public void typed_accents_survive_dictionary_substitutions()
  {
    String alias = results.apply_substitutions("ände");
    assertEquals("ande", alias);
    assertEquals("ände", Suggestions.lookup_prefix("ände", alias));
    assertEquals("ände", Suggestions.lookup_prefix("Ände", alias));
    assertEquals("ande", Suggestions.lookup_prefix("ande", alias));
    assertEquals("café", Suggestions.lookup_prefix("Café", results.apply_substitutions("Café")));
  }

  @Test public void keep_the_typed_spelling_when_aliases_share_an_index_range()
  {
    List<String> words = Arrays.asList("würde", "wurde", "schön", "schon", "Haus");
    assertEquals(1, Suggestions.matching_index(words::get, 0, 2, "wurde"));
    assertEquals(0, Suggestions.matching_index(words::get, 0, 2, "würde"));
    assertEquals(3, Suggestions.matching_index(words::get, 2, 2, "Schon"));
    assertEquals(4, Suggestions.matching_index(words::get, 4, 1, "haus"));
  }

  @Test public void lowercase_word_skips_capitalized_completions_after_cursor_move()
  {
    List<String> words = Arrays.asList("diese", "dieser", "diesem", "ist", "Istanbul", "Isthmus");
    results.rank(words::get, 0, new int[] {1, 2}, 0, false, 3);
    assertEquals(3, results.count);
    results.rank(words::get, 3, new int[] {4, 5}, 0, false, 3);
    assertEquals(1, results.count);
    assertArrayEquals(new String[] { "ist", null, null }, Arrays.copyOf(results.suggestions, 3));
  }

  @Test public void keep_nouns_umlauts_and_distinct_completions()
  {
    List<String> words = Arrays.asList("Haus", "Hause", "Hause", "Häuser");
    results.rank(words::get, 0, new int[] {1, 2, 3}, 0, false, 3);
    assertArrayEquals(new String[] { "Haus", "Hause", "Häuser" }, Arrays.copyOf(results.suggestions, 3));
  }

  @Test public void capitalize_before_removing_duplicate_corrections()
  {
    List<String> words = Arrays.asList("tastatur", "Tastatur", "Tastaturen", "Tastaturlayout");
    results.rank(words::get, -1, new int[] {0, 2}, 0, true, 3);
    results.add_matches(words::get, new int[] {1, 3}, 2, true, 3);
    assertArrayEquals(new String[] { "Tastatur", "Tastaturen", "Tastaturlayout" },
        Arrays.copyOf(results.suggestions, 3));
  }

  @Test public void prefer_completions_over_changes_to_the_typed_prefix()
  {
    List<String> words = Arrays.asList("screen", "Screenshot", "Screenshots", "Cree", "Spree");
    results.rank(words::get, -1, new int[] {0, 1, 2}, 0, false, 3);
    results.add_matches(words::get, new int[] {3, 4}, 2, false, 3);
    assertArrayEquals(new String[] { "screen", "Screenshot", "Screenshots" }, Arrays.copyOf(results.suggestions, 3));
  }

  @Test public void keep_equally_frequent_capitalized_completions()
  {
    List<String> words = Arrays.asList("screen", "Screenshot", "Screenshots", "Screening");
    results.rank(words::get, 0, new int[] {1, 2, 3}, 2, false, 3);
    assertArrayEquals(new String[] { "screen", "Screenshot", "Screenshots" }, Arrays.copyOf(results.suggestions, 3));
  }
}
